package com.techmap.classes;

import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.enums.ESubmissionStatus;
import com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ClassesDashboardService {
    private static final int HIGHLIGHT_LIMIT = 5;
    private final MongoTemplate mongo;
    private final ClassRoadmapAllocationService allocations;
    private final RoadmapVersionService versions;

    public record UpcomingItem(String classId, String className, String roadmapId, String allocationId,
                               String assignmentId, String logicalActivityId, String title, Instant dueAt,
                               String status) {}
    public record Upcoming(List<UpcomingItem> items, Map<String, UpcomingItem> nextByClass) {}
    private record ActivityKey(String allocationId, String assignmentId, String logicalActivityId) {}

    public Upcoming upcoming(String studentId) {
        return upcoming(studentId, Instant.now());
    }

    Upcoming upcoming(String studentId, Instant now) {
        var classes = mongo.find(Query.query(Criteria.where("students.userId").is(studentId)), Classroom.class)
                .stream().collect(Collectors.toMap(Classroom::getId, Function.identity()));
        if (classes.isEmpty()) return new Upcoming(List.of(), Map.of());

        List<UpcomingItem> candidates = new ArrayList<>();
        var assigned = mongo.find(Query.query(Criteria.where("classId").in(classes.keySet())), ClassRoadmapAllocation.class);
        for (var allocation : assigned) {
            Classroom classroom = classes.get(allocation.getClassId());
            if (allocation.getStartAt() != null && allocation.getStartAt().isAfter(now)) continue;
            if (!ClassAllocationAudience.includes(mongo, allocation, classroom, studentId)) continue;
            var items = learningItems(allocation);
            for (var item : items) {
                if (item.assetType() != AssetType.ASSIGNMENT || item.effectiveDeadlineAt() == null
                        || !item.effectiveDeadlineAt().isAfter(now)) continue;
                candidates.add(new UpcomingItem(classroom.getId(), classroom.getName(), allocation.getRoadmapId(),
                        allocation.getId(), item.assetId(), item.logicalActivityId(), item.title(),
                        item.effectiveDeadlineAt(), "OPEN"));
            }
        }
        if (candidates.isEmpty()) return new Upcoming(List.of(), Map.of());

        var latest = latestSubmissions(studentId, candidates);
        List<UpcomingItem> outstanding = candidates.stream()
                .filter(item -> {
                    var submission = latest.get(new ActivityKey(item.allocationId(), item.assignmentId(), item.logicalActivityId()));
                    return submission == null || (submission.getSubmittedAt() == null && submission.getStatus() != ESubmissionStatus.GRADED);
                })
                .sorted(Comparator.comparing(UpcomingItem::dueAt)
                        .thenComparing(UpcomingItem::classId)
                        .thenComparing(UpcomingItem::allocationId)
                        .thenComparing(UpcomingItem::logicalActivityId))
                .toList();
        Map<String, UpcomingItem> nextByClass = new LinkedHashMap<>();
        outstanding.forEach(item -> nextByClass.putIfAbsent(item.classId(), item));
        return new Upcoming(outstanding.stream().limit(HIGHLIGHT_LIMIT).toList(), nextByClass);
    }

    public record RecentItem(String type, String classId, String className, String roadmapId, String allocationId,
                             String title, Instant occurredAt, String nodeId, String resourceId) {}

    public List<RecentItem> recentContent(String userId) {
        Instant now = Instant.now();
        var access = new Criteria().orOperator(Criteria.where("ownerId").is(userId), Criteria.where("students.userId").is(userId));
        var classes = mongo.find(Query.query(access), Classroom.class).stream()
                .collect(Collectors.toMap(Classroom::getId, Function.identity()));
        if (classes.isEmpty()) return List.of();

        var assigned = mongo.find(Query.query(Criteria.where("classId").in(classes.keySet())), ClassRoadmapAllocation.class)
                .stream().filter(allocation -> {
                    var classroom = classes.get(allocation.getClassId());
                    return Objects.equals(classroom.getOwnerId(), userId)
                            || ((allocation.getStartAt() == null || !allocation.getStartAt().isAfter(now))
                            && ClassAllocationAudience.includes(mongo, allocation, classroom, userId));
                }).toList();
        if (assigned.isEmpty()) return List.of();
        var roadmapIds = assigned.stream().map(ClassRoadmapAllocation::getRoadmapId).distinct().toList();
        var current = mongo.find(Query.query(Criteria.where("_id").in(roadmapIds)), RoadmapPublishedCurrent.class)
                .stream().collect(Collectors.toMap(RoadmapPublishedCurrent::getRoadmapId, Function.identity()));
        var legacyNames = new HashMap<String, String>();
        List<RecentItem> items = new ArrayList<>();
        for (var allocation : assigned) {
            var classroom = classes.get(allocation.getClassId());
            String roadmapId = allocation.getRoadmapId();
            var published = current.get(roadmapId);
            String title = published == null ? legacyNames.computeIfAbsent(roadmapId, this::legacyPublishedName) : published.getName();
            if (title == null) continue;
            if (allocation.getCreatedAt() != null) {
                items.add(new RecentItem("ROADMAP_ASSIGNED", classroom.getId(), classroom.getName(), roadmapId,
                        allocation.getId(), title, allocation.getCreatedAt(), null, null));
            }
            if (published == null || published.getNodes() == null || published.getOutboxEntries() == null) continue;
            var publishedAt = new HashMap<String, Instant>();
            for (var event : published.getOutboxEntries()) {
                if (event.getChanges() == null || event.getCreatedAt() == null) continue;
                for (var change : event.getChanges()) {
                    if ("RESOURCE_PUBLISHED".equals(change.getType()) && change.getAssetIdAfter() != null) {
                        publishedAt.merge(change.getAssetIdAfter(), event.getCreatedAt(),
                                (left, right) -> left.isAfter(right) ? left : right);
                    }
                }
            }
            for (var node : published.getNodes()) {
                if (node.getResources() == null) continue;
                for (var resource : node.getResources()) {
                    Instant occurredAt = publishedAt.get(resource.getResourceId());
                    if (occurredAt == null) continue;
                    items.add(new RecentItem("RESOURCE_PUBLISHED", classroom.getId(), classroom.getName(), roadmapId,
                            allocation.getId(), resource.getTitle(), occurredAt, node.getNodeId(), resource.getResourceId()));
                }
            }
        }
        return items.stream().sorted(Comparator.comparing(RecentItem::occurredAt).reversed()
                        .thenComparing(RecentItem::allocationId).thenComparing(RecentItem::type)
                        .thenComparing(item -> Objects.toString(item.resourceId(), "")))
                .limit(HIGHLIGHT_LIMIT).toList();
    }

    private String legacyPublishedName(String roadmapId) {
        try {
            return versions.getCurrent(roadmapId).name();
        } catch (AppException exception) {
            if (exception.getErrorCode() == ErrorCode.ROADMAP_VERSION_NOT_FOUND) return null;
            throw exception;
        }
    }

    private List<ClassRoadmapAllocationDtos.AllocationActivity> learningItems(ClassRoadmapAllocation allocation) {
        try {
            return allocations.learningInventory(allocation);
        } catch (AppException exception) {
            if (exception.getErrorCode() == ErrorCode.ROADMAP_VERSION_NOT_FOUND) return List.of();
            throw exception;
        }
    }

    private Map<ActivityKey, AssignmentSubmission> latestSubmissions(String studentId, List<UpcomingItem> candidates) {
        var allocationIds = candidates.stream().map(UpcomingItem::allocationId).distinct().toList();
        var assignmentIds = candidates.stream().map(UpcomingItem::assignmentId).distinct().toList();
        var query = Query.query(Criteria.where("studentId").is(studentId)
                .and("allocationId").in(allocationIds).and("assignmentId").in(assignmentIds))
                .with(Sort.by(Sort.Direction.DESC, "submissionRound", "submittedAt", "_id"));
        query.fields().include("allocationId", "assignmentId", "logicalActivityId", "submittedAt", "status");
        Map<ActivityKey, AssignmentSubmission> latest = new HashMap<>();
        for (var submission : mongo.find(query, AssignmentSubmission.class)) {
            var key = new ActivityKey(submission.getAllocationId(), submission.getAssignmentId(), submission.getLogicalActivityId());
            latest.putIfAbsent(key, submission);
        }
        return latest;
    }
}
