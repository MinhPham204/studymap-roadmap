package com.techmap.roadmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoClients;
import com.techmap.roadmap.embedding.EmbeddingOutboxDispatcher;
import com.techmap.roadmap.embedding.EmbeddingOutboxEvent;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "EMBEDDING_TEST_MONGO_URI", matches = ".+")
@EnabledIfEnvironmentVariable(named = "EMBEDDING_TEST_RABBIT_PORT", matches = "[0-9]+")
class EmbeddingOutboxDispatcherIntegrationTest {
    @Test void unroutableAndExpiredLeaseAreRetriedWithoutLosingEvent() throws Exception {
        String uri = System.getenv("EMBEDDING_TEST_MONGO_URI");
        if (!uri.matches("^mongodb://127\\.0\\.0\\.1:[0-9]+/embedding_isolated_test\\?directConnection=true$"))
            throw new IllegalArgumentException("Only disposable isolated Mongo is permitted");
        var connection = new CachingConnectionFactory("127.0.0.1", Integer.parseInt(System.getenv("EMBEDDING_TEST_RABBIT_PORT")));
        connection.setUsername("embedding_test"); connection.setPassword("embedding-local-only");
        connection.setVirtualHost("embedding_isolated_test");
        connection.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        connection.setPublisherReturns(true);
        try (var client = MongoClients.create(uri)) {
            var mongo = new MongoTemplate(new SimpleMongoClientDatabaseFactory(client, "embedding_isolated_test"));
            if (mongo.collectionExists(EmbeddingOutboxEvent.class)) throw new IllegalStateException("Test collection must be empty");
            var admin = new RabbitAdmin(connection);
            var exchange = new DirectExchange("embedding.isolated.dispatch", true, false);
            var queue = new Queue("embedding.isolated.dispatch.queue", true, false, false);
            admin.declareExchange(exchange); admin.declareQueue(queue);
            var rabbit = new RabbitTemplate(connection); rabbit.setMandatory(true);
            var dispatcher = new EmbeddingOutboxDispatcher(mongo, rabbit, new ObjectMapper(), exchange.getName(), 5000, 3000);
            var event = EmbeddingOutboxEvent.pending("test-roadmap", 4L, Instant.now());
            mongo.insert(event);
            var byId = Query.query(Criteria.where("_id").is(event.eventId()));
            dispatcher.dispatchOne();
            assertThat(mongo.findOne(byId, EmbeddingOutboxEvent.class).status()).isEqualTo("PENDING");
            admin.declareBinding(BindingBuilder.bind(queue).to(exchange).with("ingest.node.v2"));
            dispatcher.dispatchOne();
            assertThat(mongo.findOne(byId, EmbeddingOutboxEvent.class).status()).isEqualTo("SENT");
            assertThat(rabbit.receive(queue.getName(), 3000)).isNotNull();
            // Model a crash after broker confirmation and before the sent marker.
            mongo.updateFirst(byId, new Update().set("status", "IN_FLIGHT").set("leaseToken", "crashed")
                    .set("leaseUntil", Date.from(Instant.now().minusSeconds(1))), EmbeddingOutboxEvent.class);
            dispatcher.dispatchOne();
            assertThat(mongo.findOne(byId, EmbeddingOutboxEvent.class).status()).isEqualTo("SENT");
            assertThat(rabbit.receive(queue.getName(), 3000)).isNotNull();
            // A refused connection leaves the source event available after broker recovery.
            var next = EmbeddingOutboxEvent.pending("second-roadmap", 5L, Instant.now());
            mongo.insert(next);
            var nextId = Query.query(Criteria.where("_id").is(next.eventId()));
            var offline = new CachingConnectionFactory("127.0.0.1", 1);
            offline.setConnectionTimeout(500);
            try {
                var offlineDispatcher = new EmbeddingOutboxDispatcher(mongo, new RabbitTemplate(offline),
                        new ObjectMapper(), exchange.getName(), 5000, 3000);
                offlineDispatcher.dispatchOne();
                assertThat(mongo.findOne(nextId, EmbeddingOutboxEvent.class).status()).isEqualTo("PENDING");
            } finally { offline.destroy(); }
            dispatcher.dispatchOne();
            assertThat(mongo.findOne(nextId, EmbeddingOutboxEvent.class).status()).isEqualTo("SENT");
            assertThat(rabbit.receive(queue.getName(), 3000)).isNotNull();
            if ("true".equals(System.getenv("EMBEDDING_TEST_RESTART_BROKER"))) {
                var marker = new ProcessBuilder("docker", "inspect", "--format", "{{json .Config.Labels}}",
                        "memap-embedding-dispatch-rabbit-isolated").redirectErrorStream(true).start();
                String labels = new String(marker.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).strip();
                if (marker.waitFor() != 0 || !"disposable".equals(new ObjectMapper().readTree(labels).path("memap.embedding-test").asText()))
                    throw new IllegalStateException("Broker is not the disposable test container");
                var duringRestart = EmbeddingOutboxEvent.pending("restart-roadmap", 6L, Instant.now());
                mongo.insert(duringRestart);
                var restartId = Query.query(Criteria.where("_id").is(duringRestart.eventId()));
                brokerCommand("stop_app");
                try {
                    dispatcher.dispatchOne();
                    assertThat(mongo.findOne(restartId, EmbeddingOutboxEvent.class).status()).isEqualTo("PENDING");
                } finally { brokerCommand("start_app"); }
                dispatcher.dispatchOne();
                assertThat(mongo.findOne(restartId, EmbeddingOutboxEvent.class).status()).isEqualTo("SENT");
                assertThat(rabbit.receive(queue.getName(), 3000)).isNotNull();
            }
        } finally { connection.destroy(); }
    }

    private static void brokerCommand(String command) throws Exception {
        if (!("stop_app".equals(command) || "start_app".equals(command))) throw new IllegalArgumentException();
        var process = new ProcessBuilder("docker", "exec", "memap-embedding-dispatch-rabbit-isolated", "rabbitmqctl", command)
                .redirectErrorStream(true).start();
        process.getInputStream().readAllBytes();
        if (process.waitFor() != 0) throw new IllegalStateException("Could not control disposable test broker");
    }
}
