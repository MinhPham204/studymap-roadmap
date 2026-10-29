package com.techmap.learning.service;

import com.techmap.classes.ClassActivityPlacement;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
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
        boolean usedByPublished = mongo.exists(Query.query(Criteria.where("attachments.assetId").is(assetId)
                .and("attachments.assetType").is(type)), RoadmapPublishedCurrent.class);
        boolean usedByClass = mongo.exists(Query.query(Criteria.where("assetId").is(assetId)
                .and("assetType").is(type).and("active").is(true)), ClassActivityPlacement.class);
        return !usedByPublished && !usedByClass;
    }
}
