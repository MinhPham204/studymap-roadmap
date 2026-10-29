package com.techmap.learning.migration;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.learning.entity.AssignmentSubmission;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in index migration rehearsal isolated to a disposable database. */
class AssignmentSubmissionRoundIndexMigrationTest {
    @Test
    void migratesLegacyUniqueIndexToUniqueSubmissionRoundsAndPreservesData() {
        withDisposableDatabase(mongo -> {
            createLegacyIndex(mongo);
            mongo.insert(submission("legacy-submission", "assignment-1", "student-1", null));
            var result = new AssignmentSubmissionRoundIndexMigration(mongo).apply();
            assertEquals(1, result.legacyRowsBackfilled());
            assertTrue(result.roundIndexPresent());
            assertFalse(result.legacyIndexPresent());
            assertEquals(1, mongo.findById("legacy-submission", AssignmentSubmission.class).getSubmissionRound());

            mongo.insert(submission("redo-1", "assignment-1", "student-1", 2));
            assertThrows(RuntimeException.class, () -> mongo.insert(submission("redo-duplicate", "assignment-1", "student-1", 2)));
            assertThrows(IllegalStateException.class, () -> new AssignmentSubmissionRoundIndexMigration(mongo).rollback());
            assertNotNull(mongo.findById("legacy-submission", AssignmentSubmission.class));
            assertNotNull(mongo.findById("redo-1", AssignmentSubmission.class));
        });
    }

    @Test
    void canRollbackBeforeAnyRedoRoundIsCreatedWithoutDeletingSubmission() {
        withDisposableDatabase(mongo -> {
            createLegacyIndex(mongo);
            mongo.insert(submission("legacy-submission", "assignment-1", "student-1", null));
            var migration = new AssignmentSubmissionRoundIndexMigration(mongo);
            migration.apply();
            migration.rollback();
            var indexes = mongo.indexOps(AssignmentSubmission.class).getIndexInfo().stream().map(i -> i.getName()).toList();
            assertTrue(indexes.contains(AssignmentSubmissionRoundIndexMigration.LEGACY_INDEX));
            assertFalse(indexes.contains(AssignmentSubmissionRoundIndexMigration.ROUND_INDEX));
            assertFalse(mongo.getCollection("AssignmentSubmission").find(
                    com.mongodb.client.model.Filters.eq("_id", "legacy-submission")).first().containsKey("submission_round"));
        });
    }

    private void createLegacyIndex(MongoTemplate mongo) {
        mongo.indexOps(AssignmentSubmission.class).ensureIndex(new Index()
                .on("assignment_id", Sort.Direction.ASC).on("student_id", Sort.Direction.ASC)
                .unique().named(AssignmentSubmissionRoundIndexMigration.LEGACY_INDEX));
    }

    private AssignmentSubmission submission(String id, String assignmentId, String studentId, Integer round) {
        AssignmentSubmission submission = new AssignmentSubmission();
        submission.setId(id); submission.setAssignmentId(assignmentId); submission.setStudentId(studentId);
        submission.setSubmissionRound(round);
        return submission;
    }

    private void withDisposableDatabase(java.util.function.Consumer<MongoTemplate> work) {
        String uri = System.getenv("ROADMAP_MIGRATION_REHEARSAL_URI");
        Assumptions.assumeTrue(uri != null && !uri.isBlank(), "Set ROADMAP_MIGRATION_REHEARSAL_URI to opt in");
        String database = "assignment_redo_rehearsal_" + UUID.randomUUID().toString().replace("-", "");
        try (MongoClient client = MongoClients.create(MongoClientSettings.builder()
                .applyConnectionString(new ConnectionString(uri)).build())) {
            work.accept(new MongoTemplate(client, database));
        } finally {
            try (MongoClient cleanup = MongoClients.create(MongoClientSettings.builder()
                    .applyConnectionString(new ConnectionString(uri)).build())) {
                cleanup.getDatabase(database).drop();
            }
        }
    }
}
