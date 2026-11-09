package com.techmap.classes;

import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ClassActivityPlacementRequest(@NotBlank String requestId,
        @NotNull RoadmapActivityAttachment.Scope scope,
        String nodeId, @NotNull RoadmapActivityAttachment.AssetType assetType,
        @NotBlank String assetId, Integer position) { }
