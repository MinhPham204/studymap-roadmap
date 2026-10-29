package com.techmap.learning.migration;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Run once by setting APP_LEARNING_REDO_INDEX_MIGRATION=true for a controlled deployment/rehearsal. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.learning.redo-index-migration", havingValue = "true")
public class AssignmentSubmissionRoundIndexMigrationRunner implements ApplicationRunner {
    private final AssignmentSubmissionRoundIndexMigration migration;
    @Override public void run(ApplicationArguments args) {
        AssignmentSubmissionRoundIndexMigration.Result result = migration.apply();
        if (!result.roundIndexPresent() || result.legacyIndexPresent()) {
            throw new IllegalStateException("Assignment submission round index migration did not reach its expected state");
        }
    }
}
