package com.techmap.classes;

import java.time.Instant;
import java.util.List;

public final class ClassLearningProgressDtos {
    private ClassLearningProgressDtos() {}

    public record LearningProgressResponse(
            String classId,
            Instant calculatedAt,
            ProgressSummary classProgress,
            List<AllocationSummary> allocations,
            AllocationProgress allocation,
            int page,
            int size,
            long totalStudents) {}

    public record ProgressSummary(long completed, long total, String status) {}

    public record AllocationSummary(
            String allocationId,
            String roadmapId,
            String title,
            String status,
            int eligibleStudents,
            long completed,
            long total,
            long overdue) {}

    public record AllocationProgress(
            String allocationId,
            String roadmapId,
            String roadmapVersionId,
            String title,
            String status,
            int eligibleStudents,
            ProgressSummary progress,
            List<NodeSummary> nodes,
            List<StudentRow> students) {}

    public record NodeSummary(
            String nodeId,
            String label,
            long eligible,
            long completed,
            long inProgress,
            long notStarted,
            long overdue) {}

    public record StudentRow(
            String studentId,
            String studentName,
            long completed,
            long total,
            int progressPercent,
            String learningStatus,
            long overdue,
            Instant lastLearningActivityAt,
            List<MatrixCell> cells) {}

    public record MatrixCell(String nodeId, String learningStatus, String deadlineStatus) {}
}
