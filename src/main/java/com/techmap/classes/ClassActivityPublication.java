package com.techmap.classes;

import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.entity.Quiz;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.Objects;

/** A manual asset is approved by its existing Publish/visible action, or current Published placement. */
public final class ClassActivityPublication {
    private ClassActivityPublication() {}

    public static boolean isPublished(MongoTemplate mongo, RoadmapPublishedResponse published, AssetType type, String assetId) {
        if (type == null || assetId == null) return false;
        boolean attached = published.attachments() != null && published.attachments().stream()
                .anyMatch(item -> item.getAssetType() == type && Objects.equals(item.getAssetId(), assetId));
        return switch (type) {
            case QUIZ -> {
                Quiz asset = mongo.findById(assetId, Quiz.class);
                yield asset != null && !Boolean.TRUE.equals(asset.getDeleted()) && (attached || Boolean.TRUE.equals(asset.getVisible()));
            }
            case FLASHCARD -> {
                FlashcardSet asset = mongo.findById(assetId, FlashcardSet.class);
                yield asset != null && !Boolean.TRUE.equals(asset.getDeleted()) && (attached || Boolean.TRUE.equals(asset.getVisible()));
            }
            case ASSIGNMENT -> {
                Assignment asset = mongo.findById(assetId, Assignment.class);
                yield asset != null && !Boolean.TRUE.equals(asset.getIsDeleted()) && (attached || asset.isVisible());
            }
        };
    }
}
