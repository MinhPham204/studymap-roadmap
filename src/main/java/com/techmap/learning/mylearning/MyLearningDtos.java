package com.techmap.learning.mylearning;

import jakarta.validation.constraints.*;
import java.time.LocalDateTime;

public final class MyLearningDtos {
    private MyLearningDtos() {}
    public record SaveRequest(@NotBlank String roadmapId, @NotBlank String nodeId, String resourceUrl,
            String allocationId, Boolean bookmarked, Boolean needsReview, @Size(max=50000) String note) {}
    public enum Filter { ALL, BOOKMARKED, NEEDS_REVIEW, NOTES }
    public record ResourceState(String title,String url,boolean bookmarked) {}
    public record NodeState(ItemView item,java.util.List<ResourceState> resources) {}
    public record LegacyNoteView(String id,String roadmapId,String note,java.util.Date updatedAt) {}
    public record ItemView(String id, MyLearningTargetType targetType, String roadmapId, String roadmapName,
            String nodeId, String nodeLabel, String resourceUrl, String resourceTitle, String classId,
            String allocationId, boolean bookmarked, boolean needsReview, String note, LocalDateTime updatedAt,
            MyLearningSourceStatus sourceStatus) {}
}
