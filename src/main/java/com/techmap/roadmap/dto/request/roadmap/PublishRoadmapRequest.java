package com.techmap.roadmap.dto.request.roadmap;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

public record PublishRoadmapRequest(
        @NotBlank @Size(max = 100) String publishRequestId,
        Map<String, ConflictResolution> attachmentConflictResolutions,
        Map<String, PlacementResolution> placementResolutions) {
    public PublishRoadmapRequest(String publishRequestId, Map<String, ConflictResolution> attachmentConflictResolutions) {
        this(publishRequestId, attachmentConflictResolutions, Map.of());
    }
    public enum ConflictResolution { KEEP_PUBLISHED, USE_DRAFT }
    public record PlacementResolution(@NotBlank String allocationId, @NotNull PlacementAction action, String targetNodeId) { }
    public enum PlacementAction { MOVE_TO_NODE, MOVE_TO_ROADMAP, HIDE }
}
