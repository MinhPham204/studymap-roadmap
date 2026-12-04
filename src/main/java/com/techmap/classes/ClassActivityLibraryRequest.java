package com.techmap.classes;

import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ClassActivityLibraryRequest(
        @NotBlank @Size(max = 100) String requestId,
        @NotNull RoadmapActivityAttachment.AssetType assetType,
        @NotNull RoadmapActivityAttachment.Scope scope,
        String nodeId,
        @NotBlank String sourceAssetId,
        @NotBlank @Size(max = 200) String title) { }
