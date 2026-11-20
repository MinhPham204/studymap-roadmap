package com.techmap.learning.migration;

import com.techmap.learning.entity.AssignmentSubmission;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.stereotype.Component;

/** Explicit schema operation; never run automatically against an application database. */
@Component
@RequiredArgsConstructor
public class AssignmentAllocationIndexMigration {
    public static final String SCOPED_INDEX = "idx_submission_assignment_student_allocation_activity_round_unique";
    private final MongoTemplate mongo;

    public void apply() {
        mongo.indexOps(AssignmentSubmission.class).ensureIndex(new Index().on("assignment_id", Sort.Direction.ASC)
                .on("student_id", Sort.Direction.ASC).on("allocation_id", Sort.Direction.ASC).on("logical_activity_id", Sort.Direction.ASC).on("submission_round", Sort.Direction.ASC)
                .unique().named(SCOPED_INDEX));
        dropIfPresent(AssignmentSubmissionRoundIndexMigration.LEGACY_INDEX);
        dropIfPresent(AssignmentSubmissionRoundIndexMigration.ROUND_INDEX);
    }

    public void rollback() {
        // Create the previous constraint first. Mongo rejects cross-allocation duplicates without dropping the safe index.
        mongo.indexOps(AssignmentSubmission.class).ensureIndex(new Index().on("assignment_id", Sort.Direction.ASC)
                .on("student_id", Sort.Direction.ASC).on("submission_round", Sort.Direction.ASC)
                .unique().named(AssignmentSubmissionRoundIndexMigration.ROUND_INDEX));
        dropIfPresent(SCOPED_INDEX);
    }

    private void dropIfPresent(String name) {
        if (mongo.indexOps(AssignmentSubmission.class).getIndexInfo().stream().anyMatch(index -> name.equals(index.getName())))
            mongo.indexOps(AssignmentSubmission.class).dropIndex(name);
    }
}
