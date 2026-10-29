package com.techmap.learning.dto.response;

import com.techmap.learning.entity.LearningRedoRequirement;
import java.time.Instant;

public record RedoRequirementResponse(String id, String allocationId, String roadmapId,
        String logicalActivityId, String changeEventId, String studentId, String assetId,
        String assetType, String requestedBy, String reason, Instant createdAt,
        String status, String notificationStatus, String completedResultId, Instant completedAt) {
    public static RedoRequirementResponse from(LearningRedoRequirement r) {
        return new RedoRequirementResponse(r.getId(), r.getAllocationId(), r.getRoadmapId(),
                r.getLogicalActivityId(), r.getChangeEventId(), r.getStudentId(), r.getAssetId(),
                r.getAssetType() == null ? null : r.getAssetType().name(), r.getRequestedBy(), r.getReason(),
                r.getCreatedAt(), r.getStatus() == null ? null : r.getStatus().name(),
                r.getNotificationStatus(), r.getCompletedResultId(), r.getCompletedAt());
    }
}
