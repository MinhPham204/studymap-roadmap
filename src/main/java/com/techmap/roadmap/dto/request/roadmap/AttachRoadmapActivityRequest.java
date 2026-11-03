package com.techmap.roadmap.dto.request.roadmap;

import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record AttachRoadmapActivityRequest(@NotNull RoadmapActivityAttachment.Scope scope,
        String nodeId, @NotNull RoadmapActivityAttachment.AssetType assetType,
        @NotBlank String assetId, Integer position) { }
