package com.techmap.learning.migration;

import com.techmap.learning.entity.AssignmentSubmission;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;
import java.util.List;

/** Explicit, repeatable schema migration that makes an assignment submission round the unique result key. */
@Component
@RequiredArgsConstructor
public class AssignmentSubmissionRoundIndexMigration {
    public static final String LEGACY_INDEX = "idx_submission_assignment_student_unique";
    public static final String ROUND_INDEX = "idx_submission_assignment_student_round_unique";
    private final MongoTemplate mongo;

    public Result apply() {
        requireLegacyIndexMode();
        long legacyRows = mongo.count(Query.query(Criteria.where("submissionRound").exists(false)), AssignmentSubmission.class);
        mongo.updateMulti(Query.query(Criteria.where("submissionRound").exists(false)),
                Update.update("submissionRound", 1), AssignmentSubmission.class);
        ensureIndex(ROUND_INDEX, true);
        dropIndexIfPresent(LEGACY_INDEX);
        return new Result(legacyRows, hasIndex(ROUND_INDEX), hasIndex(LEGACY_INDEX));
    }

    /** Roll back only while no redo rounds have been created. Submission records are never deleted. */
    public void rollback() {
        requireLegacyIndexMode();
        if (mongo.exists(Query.query(Criteria.where("submissionRound").gt(1)), AssignmentSubmission.class)) {
            throw new IllegalStateException("Cannot restore one-submission-per-student index after redo rounds exist");
        }
        dropIndexIfPresent(ROUND_INDEX);
        mongo.updateMulti(Query.query(Criteria.where("submissionRound").exists(true)),
                new Update().unset("submissionRound").unset("redoRequirementId"), AssignmentSubmission.class);
        ensureIndex(LEGACY_INDEX, false);
    }

    private boolean hasIndex(String name) {
        return mongo.indexOps(AssignmentSubmission.class).getIndexInfo().stream().map(IndexInfo::getName)
                .anyMatch(name::equals);
    }
    private void requireLegacyIndexMode() {
        if (hasIndex(AssignmentAllocationIndexMigration.SCOPED_INDEX))
            throw new IllegalStateException("Allocation-scoped indexes are installed. Use AssignmentAllocationIndexMigration; do not restore global uniqueness.");
    }
    private void dropIndexIfPresent(String name) {
        if (hasIndex(name)) mongo.indexOps(AssignmentSubmission.class).dropIndex(name);
    }
    private void ensureIndex(String name, boolean includeRound) {
        Index index = new Index().on("assignment_id", Sort.Direction.ASC).on("student_id", Sort.Direction.ASC);
        if (includeRound) index.on("submission_round", Sort.Direction.ASC);
        mongo.indexOps(AssignmentSubmission.class).ensureIndex(index.unique().named(name));
    }

    public record Result(long legacyRowsBackfilled, boolean roundIndexPresent, boolean legacyIndexPresent) { }
}
