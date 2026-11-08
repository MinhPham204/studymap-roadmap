package com.techmap.learning.migration;

import static org.assertj.core.api.Assertions.assertThat;

import com.mongodb.client.MongoClients;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.enums.ESubmissionStatus;
import com.techmap.learning.service.SubmissionHtmlSanitizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Runs the backfill against a real, throwaway MongoDB. Set SUBMISSION_BACKFILL_TEST_MONGO_URI to a server that holds
 * nothing you need (for example a disposable container); the test uses its own randomly named database and drops it.
 */
@EnabledIfEnvironmentVariable(named = "SUBMISSION_BACKFILL_TEST_MONGO_URI", matches = ".+")
class AssignmentSubmissionHtmlBackfillIntegrationTest {
    private static final String COLLECTION = "AssignmentSubmission";

    /** No id is set: it is generated on insert exactly as for submissions saved by the application (@MongoId String). */
    private static AssignmentSubmission row(String text) {
        var s = AssignmentSubmission.builder().assignmentId("assignment-1").roadmapId("roadmap-1").studentId("student-" + new ObjectId())
                .studentName("Student").textContent(text).status(ESubmissionStatus.GRADED).feedback("Tốt").submissionRound(1).build();
        return s;
    }

    private static Map<String, Document> raw(MongoTemplate mongo) {
        var byId = new LinkedHashMap<String, Document>();
        for (Document d : mongo.getCollection(COLLECTION).find().sort(new Document("_id", 1))) byId.put(d.get("_id").toString(), d); // @MongoId String: stored as a string, not an ObjectId
        return byId;
    }

    private static Document withoutText(Document d) {
        var copy = new Document(d);
        copy.remove("text_content");
        return copy;
    }

    @Test void dryRunWritesNothingWriteChangesOnlyTextAndASecondRunIsEmpty() {
        String dbName = "submission_backfill_it_" + new ObjectId().toHexString();
        try (var client = MongoClients.create(System.getenv("SUBMISSION_BACKFILL_TEST_MONGO_URI"))) {
            if (client.getDatabase(dbName).listCollectionNames().iterator().hasNext()) throw new IllegalStateException("Test requires a fresh database");
            var mongo = new MongoTemplate(client, dbName);
            try {
                var hostile = row("<p>Bài làm</p><script>steal()</script><img src=x onerror=steal()>");
                var onlyActive = row("<img src=x onerror=alert(1)>");
                var legacyEntity = row("Tiếng Việt & ký tự <b>đậm</b> <a href=\"javascript:alert(1)\">link</a>");
                var clean = row("<p style=\"text-align:center\">Sạch</p>");
                var noText = row(null);
                var more = new ArrayList<AssignmentSubmission>();
                for (int i = 0; i < 5; i++) more.add(row("<p onclick=\"x()\">bài " + i + "</p>")); // forces several pages
                var all = new ArrayList<>(List.of(hostile, onlyActive, legacyEntity, clean, noText));
                all.addAll(more);
                all.forEach(mongo::insert);
                int expectedScanned = all.size() - 1; // the row without text is not selected
                int expectedChanged = all.size() - 2; // everything except the clean row and the row without text

                var before = raw(mongo);
                var backfill = new AssignmentSubmissionHtmlBackfill(mongo, new SubmissionHtmlSanitizer());

                var dry = backfill.run(false, 3);
                assertThat(dry.scanned()).isEqualTo(expectedScanned);
                assertThat(dry.changed()).isEqualTo(expectedChanged);
                assertThat(dry.emptied()).isEqualTo(1);
                assertThat(raw(mongo)).isEqualTo(before); // dry-run changed nothing at all

                var write = backfill.run(true, 3);
                assertThat(write.changed()).isEqualTo(expectedChanged);
                assertThat(write.failed()).isZero();
                var after = raw(mongo);
                assertThat(after.keySet()).isEqualTo(before.keySet());
                for (String id : before.keySet()) {
                    assertThat(withoutText(after.get(id))).as("fields other than text_content, row %s", id).isEqualTo(withoutText(before.get(id)));
                }
                assertThat(after.get(hostile.getId()).getString("text_content")).isEqualTo("<p>Bài làm</p>");
                assertThat(after.get(onlyActive.getId()).getString("text_content")).isEmpty();
                assertThat(after.get(legacyEntity.getId()).getString("text_content")).isEqualTo("Tiếng Việt &amp; ký tự <b>đậm</b> link");
                assertThat(after.get(clean.getId()).getString("text_content")).isEqualTo(before.get(clean.getId()).getString("text_content"));
                assertThat(after.get(noText.getId()).containsKey("text_content") && after.get(noText.getId()).get("text_content") != null).isFalse();

                var again = backfill.run(true, 3);
                assertThat(again.changed()).isZero();
                assertThat(raw(mongo)).isEqualTo(after);
            } finally {
                client.getDatabase(dbName).drop();
            }
        }
    }
}
