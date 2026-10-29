package com.techmap.classes;

import jakarta.validation.constraints.NotBlank;

import java.time.Instant;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;

public final class ClassRoadmapAllocationDtos {
    private ClassRoadmapAllocationDtos() {}
    public record CreateRequest(@NotBlank String roadmapId) {}
    public record AllocationResponse(String allocationId, String classId, String roadmapId,
                                     String roadmapVersionId, String assignedBy,
                                     Instant createdAt, Instant updatedAt) {}
    public record PublishedAllocationResponse(AllocationResponse allocation, RoadmapPublishedResponse published) {}
}
