package com.techmap.roadmap.embedding;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Leased at-least-once publisher. Unconfirmed or unroutable messages remain retryable. */
@Component
@ConditionalOnProperty(name = "app.embedding-sync.dispatcher-enabled", havingValue = "true")
public class EmbeddingOutboxDispatcher {
    private static final Logger log = LoggerFactory.getLogger(EmbeddingOutboxDispatcher.class);
    private static final String COLLECTION = "EmbeddingSourceOutbox";
    private final MongoTemplate mongo;
    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;
    private final String exchange;
    private final Duration lease;
    private final long confirmTimeoutMillis;

    public EmbeddingOutboxDispatcher(MongoTemplate mongo,
            @Qualifier("embeddingOutboxRabbitTemplate") RabbitTemplate rabbit, ObjectMapper mapper,
            @Value("${app.embedding-sync.exchange:ai.events.exchange}") String exchange,
            @Value("${app.embedding-sync.lease-ms:60000}") long leaseMillis,
            @Value("${app.embedding-sync.confirm-timeout-ms:10000}") long confirmTimeoutMillis) {
        if (confirmTimeoutMillis < 1 || leaseMillis <= confirmTimeoutMillis) {
            throw new IllegalArgumentException("Outbox lease must exceed positive confirm timeout");
        }
        this.mongo = mongo; this.rabbit = rabbit; this.mapper = mapper; this.exchange = exchange;
        this.lease = Duration.ofMillis(leaseMillis); this.confirmTimeoutMillis = confirmTimeoutMillis;
    }

    @Scheduled(fixedDelayString = "${app.embedding-sync.dispatch-interval-ms:5000}")
    public void dispatchOne() {
        Instant now = Instant.now();
        String leaseToken = UUID.randomUUID().toString();
        Query claim = Query.query(new Criteria().orOperator(Criteria.where("status").is("PENDING"),
                new Criteria().andOperator(Criteria.where("status").is("IN_FLIGHT"), Criteria.where("leaseUntil").lt(Date.from(now)))))
                .with(Sort.by(Sort.Direction.ASC, "createdAt"));
        Update leaseUpdate = new Update().set("status", "IN_FLIGHT").set("leaseToken", leaseToken)
                .set("leaseUntil", Date.from(now.plus(lease)));
        Document event = mongo.findAndModify(claim, leaseUpdate, FindAndModifyOptions.options().returnNew(true), Document.class, COLLECTION);
        if (event == null) return;
        String eventId = event.getString("_id");
        Query owned = Query.query(Criteria.where("_id").is(eventId).and("status").is("IN_FLIGHT").and("leaseToken").is(leaseToken));
        try {
            var payload = new LinkedHashMap<String, Object>();
            payload.put("eventId", eventId);
            for (String field : new String[] {"schemaVersion", "sourceKind", "roadmapId", "roadmapRevision", "operation"}) payload.put(field, event.get(field));
            Object created = event.get("createdAt");
            payload.put("createdAt", created instanceof Date date ? date.toInstant().toString() : created.toString());
            var props = new MessageProperties();
            props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
            props.setContentEncoding(StandardCharsets.UTF_8.name());
            props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            var correlation = new CorrelationData(eventId);
            rabbit.send(exchange, "ingest.node.v2", new Message(mapper.writeValueAsBytes(payload), props), correlation);
            var confirm = correlation.getFuture().get(confirmTimeoutMillis, TimeUnit.MILLISECONDS);
            if (!confirm.isAck() || correlation.getReturned() != null) throw new IllegalStateException("Unconfirmed or unroutable event");
            mongo.updateFirst(owned, new Update().set("status", "SENT").unset("leaseToken").unset("leaseUntil"), COLLECTION);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            release(owned, eventId);
        } catch (Exception failure) {
            release(owned, eventId);
        }
    }

    private void release(Query owned, String eventId) {
        log.warn("Embedding outbox event {} was not confirmed; it remains retryable", eventId);
        mongo.updateFirst(owned, new Update().set("status", "PENDING").unset("leaseToken").unset("leaseUntil"), COLLECTION);
    }
}
