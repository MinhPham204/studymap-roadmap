package com.techmap.roadmap.config;

import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.entity.RoadMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.CompoundIndexDefinition;
import org.springframework.stereotype.Component;

/**
 * Creates the performance indexes needed by the quiz / roadmap read paths.
 *
 * <p>We intentionally do NOT rely on {@code spring.data.mongodb.auto-index-creation},
 * because that flag builds every declared index at startup — including pre-existing
 * unique indexes (e.g. {@code ux_reaction_user_roadmap} on Reaction) whose current
 * data violates the constraint, which would abort application boot. Here we create
 * only the (non-unique) indexes this service queries on, idempotently and
 * non-fatally: a failure on any single index is logged and skipped.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MongoIndexInitializer implements ApplicationRunner {

    private final MongoTemplate mongoTemplate;

    @Override
    public void run(ApplicationArguments args) {
        // RoadMap — base delete flag is `is_deleted` (BaseDocument)
        ensure(RoadMap.class, "idx_roadmap_owner",
                new Document("ownerId", 1).append("is_deleted", 1));
        ensure(RoadMap.class, "idx_roadmap_scope",
                new Document("scope", 1).append("is_deleted", 1));
        ensure(RoadMap.class, "idx_roadmap_permission_user",
                new Document("permissions.userId", 1).append("is_deleted", 1));
        ensure(RoadMap.class, "idx_roadmap_node",
                new Document("nodes.nodeId", 1).append("is_deleted", 1));

        // NodeProgressTracking — getRoadmapById lookups
        ensure(NodeProgressTracking.class, "idx_node_progress_user_roadmap",
                new Document("userId", 1).append("roadmapId", 1));

        ensure(com.techmap.learning.community.CommunityPost.class, "idx_community_post_topic",
                new Document("topic_id", 1).append("deleted", 1).append("created_at", -1));
        ensure(com.techmap.learning.community.CommunityReply.class, "idx_community_reply_post",
                new Document("post_id", 1).append("deleted", 1).append("created_at", 1));
        ensure(com.techmap.learning.community.CommunityPost.class, "idx_community_feed_recent",
                new Document("deleted", 1).append("created_at", -1).append("_id", -1));
        ensure(com.techmap.learning.community.CommunityPost.class, "idx_community_feed_replies",
                new Document("deleted", 1).append("reply_count", -1).append("created_at", -1).append("_id", -1));
        ensure(com.techmap.learning.community.CommunityPost.class, "idx_community_topic_recent",
                new Document("topic_id", 1).append("deleted", 1).append("created_at", -1).append("_id", -1));
        ensure(com.techmap.learning.community.CommunityPost.class, "idx_community_topic_replies",
                new Document("topic_id", 1).append("deleted", 1).append("reply_count", -1).append("created_at", -1).append("_id", -1));

        ensure(com.techmap.learning.mylearning.MyLearningItem.class, "idx_my_learning_user_updated",
                new Document("user_id", 1).append("updated_at", -1));

        // QuizAttempt — enrich path filters the flat `quiz_id`, base delete flag is `deleted` (BaseModel)
        ensure(QuizAttempt.class, "idx_attempt_quizid_student",
                new Document("quiz_id", 1).append("student_id", 1).append("deleted", 1));

        // Quiz — declared on the entity but never applied while auto-index-creation was off
        ensure(Quiz.class, "idx_quiz_teacher",
                new Document("teacher_id", 1).append("deleted", 1).append("created_at", -1));
        ensure(Quiz.class, "idx_quiz_roadmap",
                new Document("roadmap_id", 1).append("visible", 1).append("deleted", 1));
        ensure(Quiz.class, "idx_quiz_node",
                new Document("node_id", 1).append("visible", 1).append("deleted", 1));
    }

    private void ensure(Class<?> entity, String name, Document keys) {
        try {
            mongoTemplate.indexOps(entity)
                    .ensureIndex(new CompoundIndexDefinition(keys).named(name));
            log.info("Ensured index {} on {}", name, entity.getSimpleName());
        } catch (Exception e) {
            log.warn("Skipped index {} on {}: {}", name, entity.getSimpleName(), e.getMessage());
        }
    }
}
