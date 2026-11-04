package com.techmap.roadmap.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoClients;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.RoadmapPublishedVersion;
import com.techmap.roadmap.event.RoadmapStreamEvent;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Multiple queued autosave snapshots update one Draft and never create Published content. */
@EnabledIfEnvironmentVariable(named = "A1_LIVE_MONGO_URI", matches = ".+")
class RoadmapDraftCoalescingIntegrationTest {
    @Test void rapidSnapshotsKeepOnlyLatestDraftWithoutPublishing() {
        String database = "a1_coalesce_" + UUID.randomUUID().toString().replace("-", "");
        try (var client = MongoClients.create(System.getenv("A1_LIVE_MONGO_URI"))) {
            var mongo = new MongoTemplate(client, database);
            String roadmapId = UUID.randomUUID().toString();
            mongo.insert(RoadmapDraft.empty(roadmapId));
            var sync = new RoadmapDocumentSyncService(mongo, new ObjectMapper(),
                    mock(RoadmapCategoryRepository.class));
            for (int sequence = 1; sequence <= 6; sequence++) {
                var event = RoadmapStreamEvent.builder().eventType("DRAFT_CHECKPOINT")
                        .roadmapId(roadmapId).checkpointId(roadmapId + ":" + sequence)
                        .checkpointSequence(Integer.toString(sequence))
                        .nodes("[]").edges("[]")
                        .roadmapInfo("{\"name\":\"Edit " + sequence + "\"}").build();
                assertThat(sync.applyDraftSnapshot(event)).isTrue();
            }
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), RoadmapDraft.class)).isEqualTo(1);
            var saved = mongo.findById(roadmapId, RoadmapDraft.class);
            assertThat(saved).isNotNull();
            assertThat(saved.getCheckpointSequence()).isEqualTo(6);
            assertThat(saved.getName()).isEqualTo("Edit 6");
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), RoadmapPublishedCurrent.class)).isZero();
            assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), RoadmapPublishedVersion.class)).isZero();
        } finally {
            try (var cleanup = MongoClients.create(System.getenv("A1_LIVE_MONGO_URI"))) {
                cleanup.getDatabase(database).drop();
            }
        }
    }
}
