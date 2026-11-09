package com.techmap.roadmap.dto.request.roadmap;

import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ReplaceDraftActivityRequest(@NotBlank String expectedAssetId,
                                          @NotNull RoadmapActivityAttachment.AssetType assetType,
                                          @NotBlank String newAssetId,
                                          @NotBlank String expectedCheckpointId,
                                          long expectedCheckpointSequence,
                                          String expectedNodeId) {
    public ReplaceDraftActivityRequest(String expectedAssetId, RoadmapActivityAttachment.AssetType assetType,
            String newAssetId, String expectedCheckpointId, long expectedCheckpointSequence) {
        this(expectedAssetId, assetType, newAssetId, expectedCheckpointId, expectedCheckpointSequence, null);
    }
}
