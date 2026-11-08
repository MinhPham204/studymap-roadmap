package com.techmap.learning.migration;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Off unless {@code app.learning.submission-html-backfill=true} (env {@code APP_LEARNING_SUBMISSION_HTML_BACKFILL}).
 * Even then it only reports; it writes only when {@code app.learning.submission-html-backfill-write=true}.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.learning.submission-html-backfill", havingValue = "true")
public class AssignmentSubmissionHtmlBackfillRunner implements ApplicationRunner {
    private final AssignmentSubmissionHtmlBackfill backfill;
    @Value("${app.learning.submission-html-backfill-write:false}") private boolean write;
    @Value("${app.learning.submission-html-backfill-batch-size:200}") private int batchSize;

    @Override public void run(ApplicationArguments args) {
        var report = backfill.run(write, batchSize);
        if (report.failed() > 0) throw new IllegalStateException("Submission HTML backfill finished with " + report.failed() + " failed rows");
    }
}
