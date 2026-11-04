package com.techmap.roadmap;

import com.mongodb.client.MongoClients;
import com.techmap.roadmap.embedding.EmbeddingOutboxEvent;
import com.techmap.roadmap.embedding.EmbeddingSourceOutbox;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.repository.impl.RoadMapRevisionWriterImpl;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Opt-in only: URI must identify a dedicated disposable local replica-set container. */
@EnabledIfEnvironmentVariable(named = "EMBEDDING_TEST_MONGO_URI", matches = ".+")
class EmbeddingOutboxMongoIntegrationTest {
    @Test void createEditDeleteAndRollbackTogetherWithOutbox() {
        String uri = System.getenv("EMBEDDING_TEST_MONGO_URI");
        if (!uri.matches("^mongodb://127\\.0\\.0\\.1:[0-9]+/embedding_isolated_test\\?directConnection=true$")) {
            throw new IllegalArgumentException("Only the dedicated local disposable MongoDB test URI is permitted");
        }
        try (var client = MongoClients.create(uri)) {
            var factory = new SimpleMongoClientDatabaseFactory(client, "embedding_isolated_test");
            var mongo = new MongoTemplate(factory);
            if (mongo.collectionExists(RoadMap.class) || mongo.collectionExists(EmbeddingOutboxEvent.class)) {
                throw new IllegalStateException("Test DB is not empty; refusing to modify it");
            }
            var outbox = new EmbeddingSourceOutbox(mongo, factory, true);
            var writer = new RoadMapRevisionWriterImpl(mongo, outbox);
            var roadmap = RoadMap.builder().ownerId("isolated-test").nodes(List.of(Node.builder().nodeId("n").content("first").build())).build();
            roadmap = writer.save(roadmap);
            assertThat(roadmap.getSourceRevision()).isZero();
            var stale = mongo.findById(roadmap.getId(), RoadMap.class);
            roadmap.getNodes().get(0).setContent("updated");
            roadmap = writer.save(roadmap);
            assertThat(roadmap.getSourceRevision()).isEqualTo(1L);
            assertThatThrownBy(() -> writer.save(stale)).isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
            assertThat(stale.getSourceRevision()).isZero();
            roadmap.setNodes(List.of());
            roadmap = writer.save(roadmap);
            assertThat(roadmap.getSourceRevision()).isEqualTo(2L);
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), EmbeddingOutboxEvent.class)).isEqualTo(3);
            var snapshot = mongo.findById(roadmap.getId(), RoadMap.class);
            assertThat(snapshot.getNodes()).isEmpty();
            roadmap.setIsDeleted(true);
            roadmap = writer.save(roadmap);
            assertThat(roadmap.getSourceRevision()).isEqualTo(3L);
            assertThat(mongo.findById(roadmap.getId(), RoadMap.class).getIsDeleted()).isTrue();
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), EmbeddingOutboxEvent.class)).isEqualTo(4);
            var first = RoadMap.builder().ownerId("batch-one").build();
            var second = RoadMap.builder().ownerId("batch-two").build();
            assertThat(writer.saveAll(List.of(first, second))).hasSize(2);
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), EmbeddingOutboxEvent.class)).isEqualTo(6);
            assertThatThrownBy(() -> outbox.write(() -> {
                mongo.insert(RoadMap.builder().ownerId("rollback-only").sourceRevision(0L).build());
                throw new IllegalStateException("simulate failure");
            })).isInstanceOf(IllegalStateException.class);
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), RoadMap.class)).isEqualTo(3);
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), EmbeddingOutboxEvent.class)).isEqualTo(6);
            var realtime = new com.techmap.roadmap.service.impl.RoadmapDocumentSyncService(mongo,
                    new com.fasterxml.jackson.databind.ObjectMapper(), mock(com.techmap.roadmap.repository.impl.RoadmapCategoryRepository.class), outbox);
            var event = com.techmap.roadmap.event.RoadmapStreamEvent.builder().roadmapId(first.getId()).streamId("100-1")
                    .nodes("[{\"nodeId\":\"rt\",\"content\":\"first\"}]").edges("[]").build();
            assertThat(realtime.applySnapshot(event)).isTrue();
            assertThat(mongo.findById(first.getId(), RoadMap.class).getSourceRevision()).isEqualTo(1L);
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), EmbeddingOutboxEvent.class)).isEqualTo(7);
            assertThat(realtime.applySnapshot(event)).isTrue();
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), EmbeddingOutboxEvent.class)).isEqualTo(7);
            var staleEvent = com.techmap.roadmap.event.RoadmapStreamEvent.builder().roadmapId(first.getId()).streamId("99-9").nodes("[]").edges("[]").build();
            assertThat(realtime.applySnapshot(staleEvent)).isTrue();
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), EmbeddingOutboxEvent.class)).isEqualTo(7);
            var failingMongo = spy(mongo);
            doThrow(new IllegalStateException("outbox insertion failed")).when(failingMongo).insert(any(EmbeddingOutboxEvent.class));
            var failingWriter = new RoadMapRevisionWriterImpl(failingMongo, new EmbeddingSourceOutbox(failingMongo, factory, true));
            var rejected = RoadMap.builder().ownerId("outbox-rollback").build();
            assertThatThrownBy(() -> failingWriter.save(rejected)).isInstanceOf(IllegalStateException.class);
            assertThat(rejected.getId()).isNull();
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), RoadMap.class)).isEqualTo(3);
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), EmbeddingOutboxEvent.class)).isEqualTo(7);
            var failingRealtime = new com.techmap.roadmap.service.impl.RoadmapDocumentSyncService(failingMongo,
                    new com.fasterxml.jackson.databind.ObjectMapper(), mock(com.techmap.roadmap.repository.impl.RoadmapCategoryRepository.class),
                    new EmbeddingSourceOutbox(failingMongo, factory, true));
            var newer = com.techmap.roadmap.event.RoadmapStreamEvent.builder().roadmapId(first.getId()).streamId("100-2").nodes("[]").edges("[]").build();
            assertThatThrownBy(() -> failingRealtime.applySnapshot(newer)).isInstanceOf(IllegalStateException.class);
            assertThat(mongo.findById(first.getId(), RoadMap.class).getSourceRevision()).isEqualTo(1L);
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), EmbeddingOutboxEvent.class)).isEqualTo(7);
            var outer = new org.springframework.transaction.support.TransactionTemplate(new org.springframework.data.mongodb.MongoTransactionManager(factory));
            assertThatThrownBy(() -> outer.execute(status -> {
                writer.save(RoadMap.builder().ownerId("outer-rollback").build());
                throw new IllegalStateException("outer rollback");
            })).isInstanceOf(IllegalStateException.class);
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), RoadMap.class)).isEqualTo(3);
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), EmbeddingOutboxEvent.class)).isEqualTo(7);
        }
    }
}
