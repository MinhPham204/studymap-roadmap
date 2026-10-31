package com.techmap.roadmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.embedding.EmbeddingOutboxDispatcher;
import java.util.Date;
import java.util.UUID;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmbeddingOutboxDispatcherTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private final EmbeddingOutboxDispatcher dispatcher = new EmbeddingOutboxDispatcher(
            mongo, rabbit, new ObjectMapper(), "ai.events.exchange", 2000, 1000);

    private void claim() {
        Document event = new Document("_id", UUID.randomUUID().toString()).append("schemaVersion", 2)
                .append("sourceKind", "CURRENT").append("roadmapId", "road-1")
                .append("roadmapRevision", 4L).append("operation", "RECONCILE")
                .append("createdAt", new Date());
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(Document.class), anyString())).thenReturn(event);
    }

    @Test void confirmedPublishMarksOwnedLeaseSentAndDoesNotIncludeContent() throws Exception {
        claim();
        doAnswer(call -> {
            Message message = call.getArgument(2);
            var json = new ObjectMapper().readTree(message.getBody());
            assertThat(json.size()).isEqualTo(7);
            assertThat(json.get("roadmapRevision").asLong()).isEqualTo(4);
            CorrelationData correlation = call.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbit).send(eq("ai.events.exchange"), eq("ingest.node.v2"), any(Message.class), any(CorrelationData.class));
        dispatcher.dispatchOne();
        var update = org.mockito.ArgumentCaptor.forClass(Update.class);
        var query = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo).updateFirst(query.capture(), update.capture(), eq("EmbeddingSourceOutbox"));
        assertThat(update.getValue().getUpdateObject().toJson()).contains("SENT");
        assertThat(query.getValue().getQueryObject().toJson()).contains("leaseToken", "IN_FLIGHT");
    }

    @Test void brokerFailureReleasesLeaseForRetry() {
        claim();
        doThrow(new IllegalStateException("broker unavailable")).when(rabbit)
                .send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
        dispatcher.dispatchOne();
        var update = org.mockito.ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), update.capture(), eq("EmbeddingSourceOutbox"));
        assertThat(update.getValue().getUpdateObject().toJson()).contains("PENDING");
    }

    @Test void nackReleasesLeaseForRetry() {
        claim();
        doAnswer(call -> {
            CorrelationData correlation = call.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(false, "nack"));
            return null;
        }).when(rabbit).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
        dispatcher.dispatchOne();
        var update = org.mockito.ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), update.capture(), eq("EmbeddingSourceOutbox"));
        assertThat(update.getValue().getUpdateObject().toJson()).contains("PENDING");
    }

    @Test void publishedMessageMatchesSharedContractFixture() throws Exception {
        var event = new Document("_id", "4bc4c2e0-6e18-4a64-bc35-cb1b7cb37b6d")
                .append("schemaVersion", 2).append("sourceKind", "CURRENT").append("roadmapId", "r")
                .append("roadmapRevision", 7L).append("operation", "RECONCILE")
                .append("createdAt", Date.from(java.time.Instant.parse("2026-01-01T00:00:00Z")));
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(Document.class), anyString())).thenReturn(event);
        var fixture = new ObjectMapper().readTree(getClass().getResourceAsStream("/embedding-pointer-v2.json"));
        doAnswer(call -> {
            Message message = call.getArgument(2);
            assertThat(new ObjectMapper().readTree(message.getBody())).isEqualTo(fixture);
            CorrelationData correlation = call.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbit).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
        dispatcher.dispatchOne();
        verify(mongo).updateFirst(any(Query.class), any(Update.class), eq("EmbeddingSourceOutbox"));
    }
}
