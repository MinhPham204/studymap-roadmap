package com.techmap.classes;

import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.FlashcardStudySession;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.roadmap.entity.ResourceStudyState;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.enums.ENodeType;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.roadmap.service.impl.ResourceStudyService;
import com.techmap.classes.ClassRoadmapAllocationDtos.AllocationActivity;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Date;

import static com.techmap.classes.ClassLearningProgressDtos.*;

@Service
@RequiredArgsConstructor
public class ClassLearningProgressService {
    private final MongoTemplate mongo;
    private final RoadmapVersionService versions;
    private final ClassRoadmapAllocationService allocations;

    private record NodeRef(String id, String label) {}
    private record ResourceIdentity(String nodeId, String resourceId, String revision) {}
    private record AllocationData(ClassRoadmapAllocation allocation, String title, String status,
                                  List<Classroom.Student> students, List<NodeRef> nodes,
                                  Set<ResourceIdentity> resources,
                                  List<AllocationActivity> activities) {}

    public LearningProgressResponse get(String classId, String allocationId, String search,
            String learningStatus, Boolean overdueOnly, int requestedPage, int requestedSize, String teacherId) {
        Classroom classroom = mongo.findById(classId, Classroom.class);
        if (classroom == null || !Objects.equals(classroom.getOwnerId(), teacherId))
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);

        Instant now = Instant.now();
        var classAllocations = mongo.find(Query.query(Criteria.where("classId").is(classId)), ClassRoadmapAllocation.class)
                .stream().filter(item -> item.getStartAt() == null || !item.getStartAt().isAfter(now)).toList();
        List<AllocationData> data = new ArrayList<>();
        Set<String> completedPairs = new HashSet<>();
        Set<String> inProgressPairs = new HashSet<>();
        Map<String, String> versionsByAllocation = new HashMap<>();
        Map<String, AllocationData> dataByAllocation = new HashMap<>();
        for (ClassRoadmapAllocation allocation : classAllocations) {
            List<Classroom.Student> audience = ClassAllocationAudience.recipients(mongo, allocation, classroom);
            try {
                var published = versions.getCurrent(allocation.getRoadmapId());
                List<NodeRef> nodes = published.nodes() == null ? List.of() : published.nodes().stream()
                        .filter(node -> node.getNodeType() == ENodeType.TOPIC_NODE && node.getNodeId() != null)
                        .map(node -> new NodeRef(node.getNodeId(), node.getLabel())).toList();
                var resources = new HashSet<ResourceIdentity>();
                if (published.nodes() != null) for (var node : published.nodes()) {
                    if (node.getNodeType() != ENodeType.TOPIC_NODE || node.getNodeId() == null) continue;
                    if (node.getContent() != null && !node.getContent().isBlank())
                        resources.add(new ResourceIdentity(node.getNodeId(), "__node_content__",
                                ResourceStudyService.contentRevisionFor("__node_content__", "CONTENT", node.getContent())));
                    if (node.getResources() != null) for (ResourceNode resource : node.getResources()) {
                        if (resource != null && resource.getResourceId() != null)
                            resources.add(new ResourceIdentity(node.getNodeId(), resource.getResourceId(),
                                    allocations.resourceRevision(resource)));
                    }
                }
                List<AllocationActivity> activities = allocations.learningInventory(allocation);
                AllocationData allocationData = new AllocationData(allocation, published.name(), "AVAILABLE", audience,
                        nodes, resources, activities == null ? List.of() : activities);
                data.add(allocationData);
                dataByAllocation.put(allocation.getId(), allocationData);
                versionsByAllocation.put(allocation.getId(), allocation.getRoadmapVersionId());
            } catch (AppException exception) {
                if (exception.getErrorCode() != ErrorCode.ROADMAP_VERSION_NOT_FOUND) throw exception;
                AllocationData allocationData = new AllocationData(allocation, "Published content unavailable", "UNAVAILABLE",
                        audience, List.of(), Set.of(), List.of());
                data.add(allocationData);
                dataByAllocation.put(allocation.getId(), allocationData);
            }
        }

        var allocationIds = classAllocations.stream().map(ClassRoadmapAllocation::getId).toList();
        if (!allocationIds.isEmpty()) {
            List<ClassResourcePlacement> placements = mongo.find(Query.query(Criteria.where("allocationId").in(allocationIds)
                    .and("active").is(true)), ClassResourcePlacement.class);
            if (placements != null) for (ClassResourcePlacement placement : placements) {
                AllocationData owner = dataByAllocation.get(placement.getAllocationId());
                if (owner == null || !"AVAILABLE".equals(owner.status()) || placement.getResource() == null
                        || placement.getNodeId() == null || owner.nodes().stream().noneMatch(node -> node.id().equals(placement.getNodeId()))) continue;
                owner.resources().add(new ResourceIdentity(placement.getNodeId(), placement.getId(),
                        allocations.resourceRevision(placement.getResource(), placement.getId())));
            }
        }

        if (!classAllocations.isEmpty()) {
            Query progressQuery = Query.query(Criteria.where("allocationId").in(classAllocations.stream()
                    .map(ClassRoadmapAllocation::getId).toList()).and("trackingStatus").in(ENodeStatus.DONE, ENodeStatus.IN_PROGRESS));
            progressQuery.fields().include("allocationId", "roadmapId", "roadmapVersionId", "userId", "nodeId", "trackingStatus");
            for (NodeProgressTracking tracking : mongo.find(progressQuery, NodeProgressTracking.class)) {
                if (!Objects.equals(tracking.getRoadmapVersionId(), versionsByAllocation.get(tracking.getAllocationId()))) continue;
                AllocationData owner = data.stream().filter(item -> Objects.equals(item.allocation().getId(), tracking.getAllocationId())).findFirst().orElse(null);
                if (owner == null || !Objects.equals(owner.allocation().getRoadmapId(), tracking.getRoadmapId())
                        || owner.nodes().stream().noneMatch(node -> Objects.equals(node.id(), tracking.getNodeId()))
                        || owner.students().stream().noneMatch(student -> Objects.equals(student.userId(), tracking.getUserId()))) continue;
                String pair = key(tracking.getAllocationId(), tracking.getUserId(), tracking.getNodeId());
                if (tracking.getTrackingStatus() == ENodeStatus.DONE) completedPairs.add(pair);
                else inProgressPairs.add(pair);
            }
        }
        int page = Math.max(0, requestedPage);
        int size = Math.max(1, Math.min(requestedSize, 100));
        AllocationData selectedData = dataByAllocation.get(allocationId);
        List<String> pageStudentIds = selectedData == null || !"AVAILABLE".equals(selectedData.status()) ? List.of()
                : filteredStudents(selectedData, completedPairs, inProgressPairs, now, search, learningStatus, overdueOnly)
                        .stream().skip((long) page * size).limit(size).map(StudentRow::studentId).toList();
        Map<String, Instant> lastActivityByStudent = allocationId == null || pageStudentIds.isEmpty()
                ? Map.of() : lastLearningActivities(data, allocationId, pageStudentIds);

        List<AllocationSummary> allocationSummaries = new ArrayList<>();
        long classCompleted = 0, classTotal = 0, classOverdue = 0;
        AllocationProgress selected = null;
        long totalStudents = 0;
        for (AllocationData item : data) {
            ClassRoadmapAllocation allocation = item.allocation();
            if (!"AVAILABLE".equals(item.status())) {
                allocationSummaries.add(new AllocationSummary(allocation.getId(), allocation.getRoadmapId(), item.title(),
                        item.status(), item.students().size(), 0, 0, 0));
                if (Objects.equals(allocationId, allocation.getId())) {
                    selected = new AllocationProgress(allocation.getId(), allocation.getRoadmapId(),
                            allocation.getRoadmapVersionId(), item.title(), "UNAVAILABLE", item.students().size(),
                            new ProgressSummary(0, 0, "UNAVAILABLE"), List.of(), List.of());
                }
                continue;
            }
            long total = (long) item.students().size() * item.nodes().size();
            long completed = 0, allocationOverdue = 0;
            for (Classroom.Student student : item.students()) for (NodeRef node : item.nodes()) {
                String pair = key(allocation.getId(), student.userId(), node.id());
                if (completedPairs.contains(pair)) completed++;
                if (isOverdue(allocation, node.id(), pair, completedPairs, now)) allocationOverdue++;
            }
            allocationSummaries.add(new AllocationSummary(allocation.getId(), allocation.getRoadmapId(), item.title(),
                    "AVAILABLE", item.students().size(), completed, total, allocationOverdue));
            classCompleted += completed;
            classTotal += total;
            classOverdue += allocationOverdue;
            if (Objects.equals(allocationId, allocation.getId())) {
                selected = allocationProgress(item, completedPairs, inProgressPairs, now, search, learningStatus,
                        overdueOnly, page, size, lastActivityByStudent);
                totalStudents = filteredStudents(item, completedPairs, inProgressPairs, now, search, learningStatus, overdueOnly).size();
            }
        }
        if (allocationId != null && selected == null)
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        String classStatus = data.stream().anyMatch(item -> "UNAVAILABLE".equals(item.status())) ? "UNAVAILABLE"
                : classTotal > 0 ? "AVAILABLE" : "NO_DATA";
        return new LearningProgressResponse(classId, now,
                new ProgressSummary(classCompleted, classTotal, classStatus), allocationSummaries,
                selected, page, size, totalStudents);
    }

    private AllocationProgress allocationProgress(AllocationData data, Set<String> completedPairs,
            Set<String> inProgressPairs, Instant now, String search, String learningStatus,
            Boolean overdueOnly, int page, int size, Map<String, Instant> lastActivityByStudent) {
        List<StudentRow> allStudents = filteredStudents(data, completedPairs, inProgressPairs, now, search, learningStatus, overdueOnly);
        long total = (long) data.students().size() * data.nodes().size();
        var pageRows = allStudents.stream().skip((long) page * size).limit(size)
                .map(student -> withMatrixCells(data, student, completedPairs, inProgressPairs, now,
                        lastActivityByStudent.get(key(data.allocation().getId(), student.studentId())))).toList();
        List<NodeSummary> nodes = data.nodes().stream().map(node -> {
            long completed = 0, inProgress = 0, overdue = 0;
            for (Classroom.Student student : data.students()) {
                String pair = key(data.allocation().getId(), student.userId(), node.id());
                if (completedPairs.contains(pair)) completed++;
                else if (inProgressPairs.contains(pair)) inProgress++;
                if (isOverdue(data.allocation(), node.id(), pair, completedPairs, now)) overdue++;
            }
            return new NodeSummary(node.id(), node.label(), data.students().size(), completed, inProgress,
                    data.students().size() - completed - inProgress, overdue);
        }).toList();
        return new AllocationProgress(data.allocation().getId(), data.allocation().getRoadmapId(),
                data.allocation().getRoadmapVersionId(), data.title(), "AVAILABLE", data.students().size(),
                new ProgressSummary(data.students().stream().mapToLong(student -> data.nodes().stream()
                        .filter(node -> completedPairs.contains(key(data.allocation().getId(), student.userId(), node.id()))).count()).sum(),
                        total, total > 0 ? "AVAILABLE" : "NO_DATA"), nodes, pageRows);
    }

    private List<StudentRow> filteredStudents(AllocationData data, Set<String> completedPairs,
            Set<String> inProgressPairs, Instant now, String search, String learningStatus, Boolean overdueOnly) {
        String query = search == null ? "" : search.trim().toLowerCase(java.util.Locale.ROOT);
        String statusFilter = learningStatus == null ? "ALL" : learningStatus.trim().toUpperCase(java.util.Locale.ROOT);
        return data.students().stream().filter(student -> query.isEmpty()
                        || Objects.toString(student.displayName(), "").toLowerCase(java.util.Locale.ROOT).contains(query)
                        || Objects.toString(student.userId(), "").toLowerCase(java.util.Locale.ROOT).contains(query))
                .map(student -> {
                    long completed = 0, overdueCount = 0;
                    boolean inProgress = false;
                    for (NodeRef node : data.nodes()) {
                        String pair = key(data.allocation().getId(), student.userId(), node.id());
                        String status = completedPairs.contains(pair) ? "COMPLETED"
                                : inProgressPairs.contains(pair) ? "IN_PROGRESS" : "NOT_STARTED";
                        if ("COMPLETED".equals(status)) completed++;
                        if ("IN_PROGRESS".equals(status)) inProgress = true;
                        if (isOverdue(data.allocation(), node.id(), pair, completedPairs, now)) overdueCount++;
                    }
                    long total = data.nodes().size();
                    String status = total == 0 ? "NO_ELIGIBLE_NODES"
                            : completed == total ? "COMPLETED"
                            : inProgress || completed > 0 ? "IN_PROGRESS" : "NOT_STARTED";
                    return new StudentRow(student.userId(), student.displayName(), completed, total,
                            total == 0 ? 0 : (int) Math.round((completed * 100.0) / total), status,
                            overdueCount, null, List.of());
                })
                .filter(row -> "ALL".equals(statusFilter) || row.learningStatus().equals(statusFilter))
                .filter(row -> !Boolean.TRUE.equals(overdueOnly) || row.overdue() > 0)
                .sorted(Comparator.comparing(StudentRow::studentName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                        .thenComparing(StudentRow::studentId, Comparator.nullsLast(String::compareTo)))
                .toList();
    }

    private StudentRow withMatrixCells(AllocationData data, StudentRow student, Set<String> completedPairs,
            Set<String> inProgressPairs, Instant now, Instant lastActivityAt) {
        List<MatrixCell> cells = data.nodes().stream().map(node -> {
            String pair = key(data.allocation().getId(), student.studentId(), node.id());
            String status = completedPairs.contains(pair) ? "COMPLETED"
                    : inProgressPairs.contains(pair) ? "IN_PROGRESS" : "NOT_STARTED";
            return new MatrixCell(node.id(), status, deadlineStatus(data.allocation(), node.id(), status, now));
        }).toList();
        return new StudentRow(student.studentId(), student.studentName(), student.completed(), student.total(),
                student.progressPercent(), student.learningStatus(), student.overdue(), lastActivityAt, cells);
    }

    private Map<String, Instant> lastLearningActivities(List<AllocationData> allocations, String selectedAllocationId,
            List<String> pageStudentIds) {
        var available = allocations.stream().filter(item -> "AVAILABLE".equals(item.status())
                && Objects.equals(item.allocation().getId(), selectedAllocationId)).toList();
        var allocationIds = available.stream().map(item -> item.allocation().getId()).toList();
        var studentIds = pageStudentIds.stream().filter(Objects::nonNull).distinct().toList();
        if (allocationIds.isEmpty() || studentIds.isEmpty()) return Map.of();

        Map<String, AllocationData> byId = new HashMap<>();
        available.forEach(item -> byId.put(item.allocation().getId(), item));
        var last = new HashMap<String, Instant>();
        var resourceQuery = Query.query(Criteria.where("allocationId").in(allocationIds).and("userId").in(studentIds));
        resourceQuery.fields().include("allocationId", "roadmapId", "userId", "nodeId", "resourceId", "contentRevision",
                "openedAt", "lastPositionAt", "completedAt");
        List<ResourceStudyState> resourceStates = mongo.find(resourceQuery, ResourceStudyState.class);
        if (resourceStates != null) for (ResourceStudyState state : resourceStates) {
            AllocationData owner = byId.get(state.getAllocationId());
            if (!eligible(owner, state.getUserId()) || !Objects.equals(owner.allocation().getRoadmapId(), state.getRoadmapId())) continue;
            boolean currentResource = owner.resources().contains(new ResourceIdentity(state.getNodeId(), state.getResourceId(), state.getContentRevision()));
            if (!currentResource) continue;
            offer(last, owner.allocation().getId(), state.getUserId(), state.getOpenedAt());
            offer(last, owner.allocation().getId(), state.getUserId(), state.getLastPositionAt());
            offer(last, owner.allocation().getId(), state.getUserId(), state.getCompletedAt());
        }

        var activeActivities = available.stream().flatMap(item -> item.activities().stream()).toList();
        var logicalIds = activeActivities.stream().map(AllocationActivity::logicalActivityId).filter(Objects::nonNull).distinct().toList();
        if (logicalIds.isEmpty()) return last;

        var quizQuery = Query.query(new Criteria().andOperator(Criteria.where("allocationId").in(allocationIds),
                Criteria.where("studentId").in(studentIds), Criteria.where("logicalActivityId").in(logicalIds),
                Criteria.where("deleted").ne(true)));
        quizQuery.fields().include("allocationId", "roadmapId", "roadmapVersionId", "studentId", "logicalActivityId",
                "assetId", "startedAt", "submittedAt");
        List<QuizAttempt> attempts = mongo.find(quizQuery, QuizAttempt.class);
        if (attempts != null) for (QuizAttempt attempt : attempts) {
            AllocationData owner = byId.get(attempt.getAllocationId());
            if (!eligible(owner, attempt.getStudentId()) || !activityMatches(owner, attempt.getLogicalActivityId(),
                    com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ, attempt.getAssetId())
                    || !Objects.equals(owner.allocation().getRoadmapId(), attempt.getRoadmapId())
                    || !Objects.equals(owner.allocation().getRoadmapVersionId(), attempt.getRoadmapVersionId())) continue;
            offer(last, owner.allocation().getId(), attempt.getStudentId(), instant(attempt.getStartedAt()));
            offer(last, owner.allocation().getId(), attempt.getStudentId(), instant(attempt.getSubmittedAt()));
        }

        var assignmentQuery = Query.query(new Criteria().andOperator(Criteria.where("allocationId").in(allocationIds),
                Criteria.where("studentId").in(studentIds), Criteria.where("logicalActivityId").in(logicalIds),
                Criteria.where("isDeleted").ne(true)));
        assignmentQuery.fields().include("allocationId", "roadmapId", "roadmapVersionId", "studentId", "logicalActivityId",
                "assignmentId", "submittedAt");
        List<AssignmentSubmission> submissions = mongo.find(assignmentQuery, AssignmentSubmission.class);
        if (submissions != null) for (AssignmentSubmission submission : submissions) {
            AllocationData owner = byId.get(submission.getAllocationId());
            if (!eligible(owner, submission.getStudentId()) || !activityMatches(owner, submission.getLogicalActivityId(),
                    com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.ASSIGNMENT, submission.getAssignmentId())
                    || !Objects.equals(owner.allocation().getRoadmapId(), submission.getRoadmapId())
                    || !Objects.equals(owner.allocation().getRoadmapVersionId(), submission.getRoadmapVersionId())) continue;
            offer(last, owner.allocation().getId(), submission.getStudentId(),
                    submission.getSubmittedAt() == null ? null : submission.getSubmittedAt().toInstant());
        }

        var flashcardQuery = Query.query(new Criteria().andOperator(Criteria.where("allocationId").in(allocationIds),
                Criteria.where("studentId").in(studentIds), Criteria.where("logicalActivityId").in(logicalIds),
                Criteria.where("deleted").ne(true)));
        flashcardQuery.fields().include("allocationId", "roadmapId", "studentId", "logicalActivityId", "setId",
                "startedAt", "completedAt", "progress.lastReviewedAt");
        List<FlashcardStudySession> sessions = mongo.find(flashcardQuery, FlashcardStudySession.class);
        if (sessions != null) for (FlashcardStudySession session : sessions) {
            AllocationData owner = byId.get(session.getAllocationId());
            if (!eligible(owner, session.getStudentId()) || !activityMatches(owner, session.getLogicalActivityId(),
                    com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.FLASHCARD, session.getSetId())
                    || !Objects.equals(owner.allocation().getRoadmapId(), session.getRoadmapId())) continue;
            offer(last, owner.allocation().getId(), session.getStudentId(), instant(session.getStartedAt()));
            offer(last, owner.allocation().getId(), session.getStudentId(), instant(session.getCompletedAt()));
            if (session.getProgress() != null) session.getProgress().stream().filter(Objects::nonNull)
                    .map(FlashcardStudySession.CardProgress::getLastReviewedAt).filter(Objects::nonNull)
                    .map(ClassLearningProgressService::instant).forEach(value -> offer(last, owner.allocation().getId(), session.getStudentId(), value));
        }
        return last;
    }

    private boolean eligible(AllocationData data, String studentId) {
        return data != null && data.students().stream().anyMatch(student -> Objects.equals(student.userId(), studentId));
    }

    private boolean activityMatches(AllocationData data, String logicalId,
            com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType type, String assetId) {
        return data != null && data.activities().stream().anyMatch(activity ->
                Objects.equals(activity.logicalActivityId(), logicalId) && activity.assetType() == type
                        && Objects.equals(activity.assetId(), assetId));
    }

    private void offer(Map<String, Instant> target, String allocationId, String studentId, Instant candidate) {
        if (candidate == null) return;
        target.merge(key(allocationId, studentId), candidate, (previous, next) -> previous.isAfter(next) ? previous : next);
    }

    private static Instant instant(java.time.LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static Instant instant(Date value) {
        return value == null ? null : value.toInstant();
    }

    private String key(String allocationId, String studentId) {
        return allocationId + "|" + studentId;
    }

    private boolean isOverdue(ClassRoadmapAllocation allocation, String nodeId, String pair,
            Set<String> completedPairs, Instant now) {
        return !completedPairs.contains(pair) && deadlineStatus(allocation, nodeId, "NOT_STARTED", now).equals("OVERDUE");
    }

    private String deadlineStatus(ClassRoadmapAllocation allocation, String nodeId, String learningStatus, Instant now) {
        Instant deadline = allocations.effectiveSchedule(allocation, nodeId).deadlineAt();
        if (deadline == null) return "NO_DEADLINE";
        if ("COMPLETED".equals(learningStatus)) return "UNKNOWN";
        return now.isBefore(deadline) ? "NOT_DUE" : "OVERDUE";
    }

    private String key(String allocationId, String studentId, String nodeId) {
        return allocationId + "|" + studentId + "|" + nodeId;
    }
}
