package com.techmap.learning.service;

import com.techmap.classes.ClassActivityPlacement;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RoadmapAssetMutationGuard {
    private final MongoTemplate mongo;

    public boolean isMutable(RoadmapActivityAttachment.AssetType type, String assetId) {
        boolean usedByDraft = mongo.exists(Query.query(Criteria.where("attachments.assetId").is(assetId)
                .and("attachments.assetType").is(type)), RoadmapDraft.class);
        boolean usedByPublished = mongo.exists(Query.query(Criteria.where("attachments.assetId").is(assetId)
                .and("attachments.assetType").is(type)), RoadmapPublishedCurrent.class);
        boolean usedByClass = mongo.exists(Query.query(Criteria.where("assetId").is(assetId)
                .and("assetType").is(type).and("active").is(true)), ClassActivityPlacement.class);
        boolean usedByLegacyDirectReference = false;
        if (type == RoadmapActivityAttachment.AssetType.QUIZ) {
            var quiz = mongo.findById(assetId, com.techmap.learning.entity.Quiz.class);
            usedByLegacyDirectReference = quiz != null
                    && (org.springframework.util.StringUtils.hasText(quiz.getRoadmapId())
                    || org.springframework.util.StringUtils.hasText(quiz.getNodeId()));
            boolean usedByAttempt = mongo.exists(Query.query(Criteria.where("quizId").is(assetId)
                    .and("deleted").ne(true)), com.techmap.learning.entity.QuizAttempt.class);
            if (usedByAttempt) return false;
        }
        return !usedByDraft && !usedByPublished && !usedByClass && !usedByLegacyDirectReference;
    }
}
