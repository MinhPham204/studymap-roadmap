package com.techmap.classes;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType;
import java.util.List;

import java.time.Instant;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;

public final class ClassRoadmapAllocationDtos {
    private ClassRoadmapAllocationDtos() {}
    public record CreateRequest(@NotBlank String roadmapId, String groupId,
                                @Size(max = 1000) List<@Valid ActivityRequirement> requirements) {
        public CreateRequest(String roadmapId) { this(roadmapId, null, null); }
    }
    public record ActivityRequirement(@NotBlank String logicalActivityId, @NotNull AssetType assetType,
                                      @NotBlank String assetId, boolean required) {}
    public record RequirementsRequest(@NotNull @Size(max = 1000) List<@Valid ActivityRequirement> requirements) {}
    public record ScheduleRequest(Instant startAt, Instant deadlineAt, @Size(max = 1000) java.util.Map<String, Instant> nodeDeadlines,
                                  @Size(max = 1000) java.util.Map<String, Instant> activityDeadlines) {
        public ScheduleRequest(Instant startAt, Instant deadlineAt, java.util.Map<String, Instant> nodeDeadlines) {
            this(startAt, deadlineAt, nodeDeadlines, null);
        }
    }
    public record EffectiveSchedule(Instant startAt, Instant deadlineAt) {}
    public record AllocationActivity(String logicalActivityId, String placementId, String nodeId, AssetType assetType,
                                     String assetId, String title, boolean required, Instant effectiveStartAt, Instant effectiveDeadlineAt) {}
    public record AllocationResponse(String allocationId, String classId, String roadmapId,
                                     String roadmapVersionId, String assignedBy,
                                     Instant createdAt, Instant updatedAt, String groupId,
                                     List<ActivityRequirement> requirements, Instant startAt, Instant deadlineAt,
                                     java.util.Map<String, Instant> nodeDeadlines, java.util.Map<String, Instant> activityDeadlines) {}
    public record PublishedAllocationResponse(AllocationResponse allocation, RoadmapPublishedResponse published) {}
    public record LearningProgressResponse(String roadmapId, String allocationId, String roadmapVersionId,
            List<NodeProgressItem> nodes, List<ItemProgressItem> items) {}
    public record NodeProgressItem(String nodeId, String status) {}
    public record ItemProgressItem(String type, String nodeId, String itemId, String logicalActivityId, String status, Boolean required) {
        public ItemProgressItem(String type, String nodeId, String itemId, String logicalActivityId, String status) {
            this(type, nodeId, itemId, logicalActivityId, status, null);
        }
    }
}
