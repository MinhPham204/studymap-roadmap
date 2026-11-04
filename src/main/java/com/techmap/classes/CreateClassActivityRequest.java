package com.techmap.classes;

import com.techmap.learning.enums.EAssignmentType;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateClassActivityRequest(
        @NotBlank @Size(max = 100) String requestId,
        @NotNull RoadmapActivityAttachment.AssetType assetType,
        @NotBlank String nodeId,
        @NotBlank @Size(max = 255) String title,
        @Size(max = 2000) String description,
        EAssignmentType assignmentType,
        Integer durationMinutes,
        Integer maxAttempts) { }
