package com.techmap.classes;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.Edge;

public final class AllocationDtos {
    private AllocationDtos() {}
    public record PublishRequest(List<String> quizIds, List<String> flashcardIds,
                                 List<String> assignmentIds, boolean approveContent) {}
    public record Content(String kind, String contentId, String nodeId, String title) {}
    public record VersionSummary(String versionId, String roadmapId, String name, Instant publishedAt,
                                 List<Content> contents) {}
    public record Source(String roadmapId, String name, List<Content> contents) {}
    public record AssignedRoadmap(String classId, String allocationId, String roadmapId, String versionId,
                                  String className, String name, Schedule schedule, boolean started) {}
    public record Schedule(Instant startsAt, Instant deadline, Map<String, Instant> nodeDeadlines) {}
    public record CreateRequest(String roadmapId, String versionId, String groupId,
                                List<String> contentKeys, String completionRequirements, Schedule schedule) {}
    public record SwitchRequest(String versionId, List<String> contentKeys, long revision) {}
    public record ScheduleRequest(Schedule schedule, long revision) {}
    public record AllocationResponse(String allocationId, String classId, String roadmapId, String versionId,
                                     String groupId, String name, List<Content> contents, String completionRequirements,
                                     Schedule schedule, long revision, boolean started, boolean overdue,
                                     List<Node> nodes, List<Edge> edges) {}
}
