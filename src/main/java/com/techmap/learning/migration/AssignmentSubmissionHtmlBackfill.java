package com.techmap.learning.migration;

import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.service.SubmissionHtmlSanitizer;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Cleans the text of submissions stored before sanitizing existed. Reads already return clean text, so this only makes
 * the stored data match.
 *
 * <p>Dry-run unless {@code write} is true: it reports what would change and writes nothing. In write mode only the
 * {@code textContent} field of each row that differs is updated; nothing is deleted and no other field is touched.
 * Safe to repeat: sanitizing is idempotent, so a second run reports 0. The removed part of a changed row cannot be
 * recovered, so take a backup of the collection before writing. Logs contain counts and ids, never submission text.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.learning.submission-html-backfill", havingValue = "true")
public class AssignmentSubmissionHtmlBackfill {
    private final MongoTemplate mongo;
    private final SubmissionHtmlSanitizer sanitizer;

    /**
     * @param changed rows that differ from their sanitized form (written in write mode, would be written otherwise)
     * @param emptied rows that have no visible text after sanitizing (they contained only active content)
     * @param failed  rows whose update was attempted and failed
     */
    public record Report(boolean write, long scanned, long changed, long emptied, long failed, List<String> changedIds) {}

    public Report run(boolean write, int batchSize) {
        int batch = Math.max(1, batchSize);
        long scanned = 0, changed = 0, emptied = 0, failed = 0;
        var changedIds = new ArrayList<String>();
        String lastId = null;
        while (true) {
            Criteria criteria = Criteria.where("textContent").ne(null);
            if (lastId != null) criteria = criteria.and("id").gt(lastId);
            List<AssignmentSubmission> page = mongo.find(Query.query(criteria).with(Sort.by("id")).limit(batch), AssignmentSubmission.class);
            if (page == null || page.isEmpty()) break;
            for (AssignmentSubmission row : page) {
                lastId = row.getId();
                scanned++;
                String text = row.getTextContent();
                if (text == null) continue;
                String clean = sanitizer.sanitize(text);
                if (clean.equals(text)) continue;
                changed++;
                changedIds.add(row.getId());
                if (!sanitizer.hasVisibleText(clean)) emptied++;
                if (write) {
                    try {
                        mongo.updateFirst(Query.query(Criteria.where("id").is(row.getId())), Update.update("textContent", clean), AssignmentSubmission.class);
                    } catch (RuntimeException failure) {
                        failed++;
                        log.error("Submission HTML backfill failed for id={} reason={}", row.getId(), failure.getClass().getSimpleName());
                    }
                }
            }
            if (page.size() < batch) break;
        }
        log.info("Submission HTML backfill {}: scanned={} changed={} emptied={} failed={}",
                write ? "WRITE" : "DRY-RUN", scanned, changed, emptied, failed);
        if (!changedIds.isEmpty()) log.info("Submission HTML backfill {} ids: {}", write ? "changed" : "would change", changedIds);
        return new Report(write, scanned, changed, emptied, failed, List.copyOf(changedIds));
    }
}
