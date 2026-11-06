package com.techmap.classes;

import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record OverridePublishedActivityRequest(@NotBlank String requestId,
        @NotBlank String expectedAssetId, @NotBlank String newAssetId,
        @NotNull RoadmapActivityAttachment.AssetType assetType,
        @NotBlank String expectedPublishEventId) { }
