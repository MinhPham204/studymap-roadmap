package com.techmap.roadmap.dto.request.roadmap;

import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ReplacePublishedActivityRequest(@NotBlank String requestId,
        @NotBlank String expectedPublishEventId, String logicalActivityId, @NotBlank String expectedAssetId,
        @NotNull RoadmapActivityAttachment.AssetType assetType, @NotBlank String newAssetId) { }
