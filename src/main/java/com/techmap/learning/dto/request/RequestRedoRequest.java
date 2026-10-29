package com.techmap.learning.dto.request;

import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record RequestRedoRequest(
        @NotBlank @Size(max = 120) String logicalActivityId,
        @NotBlank @Size(max = 120) String changeEventId,
        @NotNull RoadmapActivityAttachment.AssetType assetType,
        @NotBlank String assetId,
        @NotNull @Size(min = 1) List<@NotBlank String> studentIds,
        @NotBlank @Size(max = 500) String reason) { }
