package com.techmap.roadmap.migration;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.RoadmapPublishedVersion;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Opt-in rehearsal using a newly generated, disposable database; never points at the URI's configured database. */
class RoadmapLegacyDataMigrationRehearsalTest {
    @Test
    void migratesAndRollsBackSyntheticLegacyRecordsInAnIsolatedDatabase() {
        String uri = System.getenv("ROADMAP_MIGRATION_REHEARSAL_URI");
        Assumptions.assumeTrue(uri != null && !uri.isBlank(), "Set ROADMAP_MIGRATION_REHEARSAL_URI to opt in");
        String dbName = "roadmap_migration_rehearsal_" + UUID.randomUUID().toString().replace("-", "");
        String migrationId = "rehearsal-" + UUID.randomUUID();
        try (MongoClient client = MongoClients.create(MongoClientSettings.builder()
                .applyConnectionString(new ConnectionString(uri)).build())) {
            MongoTemplate mongo = new MongoTemplate(client, dbName);
            RoadmapPublishedVersion legacy = RoadmapPublishedVersion.builder().id("legacy-v1")
                    .roadmapId("roadmap-1").versionNumber(1).name("Legacy roadmap").description("original")
                    .publishedBy("teacher-1").build();
            mongo.insert(legacy);
            mongo.insert(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1")
                    .roadmapVersionId(legacy.getId()).build());
            QuizAttempt attempt = new QuizAttempt();
            attempt.setId("attempt-1"); attempt.setAllocationId("allocation-1");
            attempt.setRoadmapVersionId("legacy-v1"); attempt.setAssetId("quiz-1");
            mongo.insert(attempt);
            AssignmentSubmission submission = new AssignmentSubmission();
            submission.setId("submission-1"); submission.setAllocationId("allocation-1");
            submission.setRoadmapVersionId("legacy-v1"); submission.setAssetId("assignment-1");
            mongo.insert(submission);
            RoadmapDraft draft = RoadmapDraft.builder().id("roadmap-1").roadmapId("roadmap-1")
                    .baseRoadmapVersionId("legacy-v1").name("Legacy draft").build();
            mongo.insert(draft);

            RoadmapLegacyDataMigration migration = new RoadmapLegacyDataMigration(mongo);
            var result = migration.apply(migrationId);
            assertEquals(1, result.currentPublishedCreated());
            assertEquals(1, result.baselineEventsCreated());
            assertEquals(1, result.allocationsBackfilled());
            assertEquals(2, result.resultsBackfilled());
            assertEquals("Legacy roadmap", mongo.findById("roadmap-1", RoadmapPublishedCurrent.class).getName());
            assertEquals("roadmap-1", mongo.findById("allocation-1", ClassRoadmapAllocation.class).getRoadmapId());
            assertEquals("legacy-v1", mongo.findById("attempt-1", QuizAttempt.class).getRoadmapVersionId());
            assertEquals("legacy-v1", mongo.findById("submission-1", AssignmentSubmission.class).getRoadmapVersionId());
            assertNull(mongo.findById("attempt-1", QuizAttempt.class).getContentSnapshotJson(),
                    "Migration must not fabricate a historical content snapshot");
            assertEquals(1, mongo.count(org.springframework.data.mongodb.core.query.Query
                    .query(org.springframework.data.mongodb.core.query.Criteria.where("roadmapId").is("roadmap-1")),
                    RoadmapPublishedVersion.class), "Legacy version must remain readable");

            migration.rollback(migrationId);
            assertNull(mongo.findById("roadmap-1", RoadmapPublishedCurrent.class));
            assertNull(mongo.findById("allocation-1", ClassRoadmapAllocation.class).getRoadmapId());
            assertNull(mongo.findById("attempt-1", QuizAttempt.class).getRoadmapId());
            assertNull(mongo.findById("submission-1", AssignmentSubmission.class).getRoadmapId());
            assertEquals("legacy-v1", mongo.findById("roadmap-1", RoadmapDraft.class).getBaseRoadmapVersionId());
            assertEquals(1, mongo.count(org.springframework.data.mongodb.core.query.Query
                    .query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is("legacy-v1")),
                    RoadmapPublishedVersion.class));
        } finally {
            try (MongoClient cleanupClient = MongoClients.create(MongoClientSettings.builder()
                    .applyConnectionString(new ConnectionString(uri)).build())) {
                cleanupClient.getDatabase(dbName).drop();
            }
        }
    }
}
