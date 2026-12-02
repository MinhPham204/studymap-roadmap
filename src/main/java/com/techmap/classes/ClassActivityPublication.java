package com.techmap.classes;

import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.entity.Quiz;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.Objects;

/** A class may use an asset approved by visibility, library listing, or its current Published placement. */
public final class ClassActivityPublication {
    private ClassActivityPublication() {}

    public static boolean isPublished(MongoTemplate mongo, RoadmapPublishedResponse published, AssetType type, String assetId) {
        if (type == null || assetId == null) return false;
        boolean attached = published.attachments() != null && published.attachments().stream()
                .anyMatch(item -> item.getAssetType() == type && Objects.equals(item.getAssetId(), assetId));
        return switch (type) {
            case QUIZ -> {
                Quiz asset = mongo.findById(assetId, Quiz.class);
                yield asset != null && !Boolean.TRUE.equals(asset.getDeleted())
                        && (attached || Boolean.TRUE.equals(asset.getVisible()) || !Boolean.FALSE.equals(asset.getLibraryListed()));
            }
            case FLASHCARD -> {
                FlashcardSet asset = mongo.findById(assetId, FlashcardSet.class);
                yield asset != null && !Boolean.TRUE.equals(asset.getDeleted())
                        && (attached || Boolean.TRUE.equals(asset.getVisible()) || !Boolean.FALSE.equals(asset.getLibraryListed()));
            }
            case ASSIGNMENT -> {
                Assignment asset = mongo.findById(assetId, Assignment.class);
                yield asset != null && !Boolean.TRUE.equals(asset.getIsDeleted())
                        && (attached || asset.isVisible() || !Boolean.FALSE.equals(asset.getLibraryListed()));
            }
        };
    }

    /** An active allocation placement grants class-scoped use even when the copied asset is not globally listed. */
    public static boolean isUsableInAllocation(MongoTemplate mongo, AssetType type, String assetId) {
        if (type == null || assetId == null) return false;
        return switch (type) {
            case QUIZ -> {
                Quiz asset = mongo.findById(assetId, Quiz.class);
                yield asset != null && !Boolean.TRUE.equals(asset.getDeleted());
            }
            case FLASHCARD -> {
                FlashcardSet asset = mongo.findById(assetId, FlashcardSet.class);
                yield asset != null && !Boolean.TRUE.equals(asset.getDeleted());
            }
            case ASSIGNMENT -> {
                Assignment asset = mongo.findById(assetId, Assignment.class);
                yield asset != null && !Boolean.TRUE.equals(asset.getIsDeleted());
            }
        };
    }
}
