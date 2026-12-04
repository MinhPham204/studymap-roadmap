package com.techmap.classes;

import com.techmap.learning.enums.EAssignmentType;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateClassActivityRequest(
        @NotBlank @Size(max = 100) String requestId,
        @NotNull RoadmapActivityAttachment.AssetType assetType,
        RoadmapActivityAttachment.Scope scope,
        String nodeId,
        @NotBlank @Size(max = 255) String title,
        @Size(max = 2000) String description,
        EAssignmentType assignmentType,
        Integer durationMinutes,
        Integer maxAttempts,
        Integer passingScore) {
    public CreateClassActivityRequest(String requestId, RoadmapActivityAttachment.AssetType assetType, String nodeId,
            String title, String description, EAssignmentType assignmentType, Integer durationMinutes, Integer maxAttempts) {
        this(requestId, assetType, null, nodeId, title, description, assignmentType, durationMinutes, maxAttempts, null);
    }
}
