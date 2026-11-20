package com.techmap.learning.migration;

import com.techmap.learning.entity.FlashcardStudySession;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.PartialIndexFilter;
import org.springframework.stereotype.Component;

/** Explicit opt-in DDL for new scoped sessions; excludes every unscoped legacy record. */
@Component @RequiredArgsConstructor
public class FlashcardAllocationIndexMigration {
    private final MongoTemplate mongo;
    public void apply() {
        mongo.indexOps(FlashcardStudySession.class).ensureIndex(new Index().on("allocation_id", Sort.Direction.ASC)
                .on("logical_activity_id", Sort.Direction.ASC).on("set_id", Sort.Direction.ASC).on("student_id", Sort.Direction.ASC)
                .unique().named("idx_flashcard_active_allocation_position").partial(PartialIndexFilter.of(Document.parse(
                        "{'allocation_id':{'$type':'string'},'logical_activity_id':{'$type':'string'},'status':'IN_PROGRESS','deleted':false}"))));
    }
}
