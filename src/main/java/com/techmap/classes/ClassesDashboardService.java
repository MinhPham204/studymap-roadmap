package com.techmap.classes;

import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.entity.FlashcardStudySession;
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
import java.time.ZoneOffset;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.entity.ResourceStudyState;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.enums.ENodeType;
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

    public record ClassSubmissionRow(String submissionId, String studentId, String studentName, String allocationId,
            String roadmapId, String roadmapTitle, String logicalActivityId, String assignmentId, String title, Integer round,
            Instant submittedAt, Instant deadlineAt, String status, Integer grade, boolean late, boolean missing) {}
    public record StudentNode(String nodeId, String label, boolean completed) {}
    public record StudentRoadmap(String roadmapId, String allocationId, String title, long completed, long total,
            List<StudentNode> nodes) {}
    public record StudentActivity(String activityId, String allocationId, String logicalActivityId,
            String type, String title, String status, String score, Integer round, Instant recordedAt,
            Instant deadlineAt, boolean late) {}
    public record StudentLearningDetail(String studentId, String studentName, List<StudentRoadmap> roadmaps,
            List<ClassSubmissionRow> submissions, List<StudentActivity> activityHistory) {}
    public record LeaderboardEntry(String studentId, String displayName, Integer rank, BigDecimal score,
            boolean provisional, BigDecimal learningProgress, BigDecimal quizPerformance,
            BigDecimal assignmentPerformance, BigDecimal onTimeCompletion) {}
    public record DashboardProgress(long completed, long total, String status) {}
    public record RoadmapProgressRow(String roadmapId, String allocationId, String title, long completed, long total, String status) {}
    public record DashboardDeadline(String allocationId, String logicalActivityId, String activityType, String title, Instant dueAt,
            int submittedStudents, int assignedStudents) {}
    public record ClassDashboard(int studentCount, DashboardProgress progress, List<RoadmapProgressRow> roadmaps,
            List<DashboardDeadline> upcomingDeadlines, int pendingReviewCount, int overdueStudents) {}

    public ClassDashboard dashboard(String classId, String teacherId) {
        Classroom classroom = mongo.findById(classId, Classroom.class);
        if (classroom == null || !Objects.equals(classroom.getOwnerId(), teacherId))
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        Instant now = Instant.now();
        var roster = classroom.getStudents() == null ? List.<Classroom.Student>of() : classroom.getStudents();
        var classAllocations = mongo.find(Query.query(Criteria.where("classId").is(classId)), ClassRoadmapAllocation.class).stream()
                .filter(allocation -> allocation.getStartAt() == null || !allocation.getStartAt().isAfter(now)).toList();
        var progressRows = new ArrayList<RoadmapProgressRow>();
        var completedByAllocation = new HashMap<String, Set<String>>();
        Map<String, Set<String>> nodesByAllocation = new HashMap<>();
        Map<String, String> versionByAllocation = new HashMap<>();
        for (var allocation : classAllocations) {
            versionByAllocation.put(allocation.getId(), allocation.getRoadmapVersionId());
            try {
                var published = versions.getCurrent(allocation.getRoadmapId());
                var nodeIds = published.nodes() == null ? Set.<String>of() : published.nodes().stream()
                        .filter(node -> node.getNodeType() == ENodeType.TOPIC_NODE && node.getNodeId() != null)
                        .map(com.techmap.roadmap.entity.Node::getNodeId).collect(Collectors.toSet());
                nodesByAllocation.put(allocation.getId(), nodeIds);
                long eligible = ClassAllocationAudience.recipients(mongo, allocation, classroom).size();
                progressRows.add(new RoadmapProgressRow(allocation.getRoadmapId(), allocation.getId(), published.name(),
                        0, (long) nodeIds.size() * eligible, "AVAILABLE"));
            } catch (AppException unavailable) {
                if (unavailable.getErrorCode() != ErrorCode.ROADMAP_VERSION_NOT_FOUND) throw unavailable;
                nodesByAllocation.put(allocation.getId(), Set.of());
                progressRows.add(new RoadmapProgressRow(allocation.getRoadmapId(), allocation.getId(), "Published content unavailable", 0, 0, "UNAVAILABLE"));
            }
        }
        var allocationIds = classAllocations.stream().map(ClassRoadmapAllocation::getId).toList();
        if (!allocationIds.isEmpty()) {
            var query = Query.query(Criteria.where("allocationId").in(allocationIds).and("trackingStatus").is(ENodeStatus.DONE));
            query.fields().include("allocationId", "roadmapVersionId", "userId", "nodeId");
            for (var tracking : mongo.find(query, NodeProgressTracking.class)) {
                var allowedNodes = nodesByAllocation.getOrDefault(tracking.getAllocationId(), Set.of());
                if (allowedNodes.contains(tracking.getNodeId())
                        && Objects.equals(tracking.getRoadmapVersionId(), versionByAllocation.get(tracking.getAllocationId())))
                    completedByAllocation.computeIfAbsent(tracking.getAllocationId(), ignored -> new HashSet<>())
                            .add(tracking.getUserId() + "|" + tracking.getNodeId());
            }
        }
        long completed = 0, total = 0;
        for (int i = 0; i < progressRows.size(); i++) {
            var row = progressRows.get(i);
            var allocation = classAllocations.stream().filter(item -> Objects.equals(item.getId(), row.allocationId())).findFirst().orElseThrow();
            var eligibleIds = ClassAllocationAudience.recipients(mongo, allocation, classroom).stream().map(Classroom.Student::userId).collect(Collectors.toSet());
            long allocationCompleted = completedByAllocation.getOrDefault(row.allocationId(), Set.of()).stream()
                    .filter(value -> eligibleIds.contains(value.substring(0, value.indexOf('|')))).count();
            progressRows.set(i, new RoadmapProgressRow(row.roadmapId(), row.allocationId(), row.title(), allocationCompleted, row.total(), row.status()));
            completed += allocationCompleted;
            total += row.total();
        }
        var rows = submissions(classId, teacherId);
        var latest = new HashMap<String, ClassSubmissionRow>();
        for (var row : rows) if (row.submissionId() != null) {
            String key = row.studentId() + "|" + row.allocationId() + "|" + row.logicalActivityId();
            latest.merge(key, row, (old, next) -> Integer.compare(Objects.requireNonNullElse(old.round(), 0),
                    Objects.requireNonNullElse(next.round(), 0)) <= 0 ? next : old);
        }
        int pending = (int) latest.values().stream().filter(row -> "PENDING".equals(row.status()) || "SUBMITTED".equals(row.status())).count();
        int overdue = (int) rows.stream().filter(ClassSubmissionRow::missing).map(ClassSubmissionRow::studentId).distinct().count();
        Map<String, Set<String>> submittedByDeadline = new HashMap<>();
        rows.stream().filter(row -> row.submittedAt() != null).forEach(row -> submittedByDeadline
                .computeIfAbsent(row.allocationId() + "|" + row.logicalActivityId(), ignored -> new HashSet<>()).add(row.studentId()));
        var quizAttempts = allocationIds.isEmpty() ? List.<QuizAttempt>of()
                : mongo.find(Query.query(Criteria.where("allocationId").in(allocationIds)), QuizAttempt.class);
        var flashcardSessions = allocationIds.isEmpty() ? List.<FlashcardStudySession>of()
                : mongo.find(Query.query(Criteria.where("allocationId").in(allocationIds)), FlashcardStudySession.class);
        var deadlines = new ArrayList<DashboardDeadline>();
        for (var allocation : classAllocations) {
            var eligible = ClassAllocationAudience.recipients(mongo, allocation, classroom).stream()
                    .map(Classroom.Student::userId).collect(Collectors.toSet());
            for (var activity : learningItems(allocation)) {
                Instant due = activity.effectiveDeadlineAt();
                if (due == null || !due.isAfter(now) || due.isAfter(now.plusSeconds(7 * 24 * 60 * 60)) || eligible.isEmpty()) continue;
                String key = allocation.getId() + "|" + activity.logicalActivityId();
                Set<String> submitted = new HashSet<>(submittedByDeadline.getOrDefault(key, Set.of()));
                if (activity.assetType() == AssetType.QUIZ) quizAttempts.stream().filter(attempt ->
                        Objects.equals(allocation.getId(), attempt.getAllocationId())
                                && Objects.equals(activity.logicalActivityId(), attempt.getLogicalActivityId())
                                && Objects.equals(activity.assetId(), attempt.getAssetId()) && attempt.getSubmittedAt() != null
                                && eligible.contains(attempt.getStudentId())).forEach(attempt -> submitted.add(attempt.getStudentId()));
                if (activity.assetType() == AssetType.FLASHCARD) flashcardSessions.stream().filter(session ->
                        Objects.equals(allocation.getId(), session.getAllocationId())
                                && Objects.equals(activity.logicalActivityId(), session.getLogicalActivityId())
                                && Objects.equals(activity.assetId(), session.getSetId()) && session.getCompletedAt() != null
                                && eligible.contains(session.getStudentId())).forEach(session -> submitted.add(session.getStudentId()));
                deadlines.add(new DashboardDeadline(allocation.getId(), activity.logicalActivityId(), activity.assetType().name(),
                        activity.title(), due, submitted.size(), eligible.size()));
            }
        }
        deadlines.sort(Comparator.comparing(DashboardDeadline::dueAt));
        var deadlineHighlights = deadlines.stream().limit(HIGHLIGHT_LIMIT).toList();
        String progressStatus = progressRows.stream().anyMatch(row -> "UNAVAILABLE".equals(row.status())) ? "UNAVAILABLE"
                : total > 0 ? "AVAILABLE" : "NO_DATA";
        return new ClassDashboard(roster.size(), new DashboardProgress(completed, total, progressStatus), progressRows,
                deadlineHighlights, pending, overdue);
    }

    public StudentLearningDetail studentDetail(String classId, String studentId, String teacherId) {
        return studentDetail(classId, studentId, teacherId, null);
    }

    public StudentLearningDetail studentDetail(String classId, String studentId, String teacherId, String allocationId) {
        Classroom classroom = mongo.findById(classId, Classroom.class);
        boolean isMember = classroom != null && classroom.getStudents() != null
                && classroom.getStudents().stream().anyMatch(student -> Objects.equals(student.userId(), studentId));
        if (classroom == null || !Objects.equals(classroom.getOwnerId(), teacherId) || !isMember)
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        var allocationsForStudent = mongo.find(Query.query(Criteria.where("classId").is(classId)), ClassRoadmapAllocation.class)
                .stream().filter(allocation -> (allocationId == null || Objects.equals(allocationId, allocation.getId()))
                        && (allocation.getStartAt() == null || !allocation.getStartAt().isAfter(Instant.now()))
                        && ClassAllocationAudience.includes(mongo, allocation, classroom, studentId)).toList();
        if (allocationId != null && allocationsForStudent.isEmpty())
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        var done = new HashMap<String, Set<String>>();
        if (!allocationsForStudent.isEmpty()) {
            var query = Query.query(Criteria.where("allocationId").in(allocationsForStudent.stream().map(ClassRoadmapAllocation::getId).toList())
                    .and("userId").is(studentId).and("trackingStatus").is(ENodeStatus.DONE));
            query.fields().include("allocationId", "nodeId", "roadmapVersionId");
            var allocationVersions = allocationsForStudent.stream().collect(Collectors.toMap(
                    ClassRoadmapAllocation::getId, ClassRoadmapAllocation::getRoadmapVersionId));
            mongo.find(query, NodeProgressTracking.class).stream()
                    .filter(item -> Objects.equals(item.getRoadmapVersionId(), allocationVersions.get(item.getAllocationId())))
                    .forEach(item -> done.computeIfAbsent(item.getAllocationId(), ignored -> new HashSet<>()).add(item.getNodeId()));
        }
        var roadmaps = new ArrayList<StudentRoadmap>();
        var currentResources = new HashMap<String, String>();
        for (var allocation : allocationsForStudent) {
            try {
                var published = versions.getCurrent(allocation.getRoadmapId());
                var nodes = published.nodes() == null ? List.<com.techmap.roadmap.entity.Node>of() : published.nodes().stream()
                        .filter(node -> node.getNodeType() == com.techmap.roadmap.enums.ENodeType.TOPIC_NODE && node.getNodeId() != null).toList();
                nodes.stream().filter(node -> node.getResources() != null).forEach(node -> node.getResources().forEach(resource ->
                        currentResources.put(allocation.getId() + "|" + resource.getResourceId(), resource.getTitle())));
                var completedIds = done.getOrDefault(allocation.getId(), Set.of());
                var nodeViews = nodes.stream().map(node -> new StudentNode(node.getNodeId(), node.getLabel(), completedIds.contains(node.getNodeId()))).toList();
                roadmaps.add(new StudentRoadmap(allocation.getRoadmapId(), allocation.getId(), published.name(),
                        nodeViews.stream().filter(StudentNode::completed).count(), nodeViews.size(), nodeViews));
            } catch (AppException unavailable) {
                if (unavailable.getErrorCode() != ErrorCode.ROADMAP_VERSION_NOT_FOUND) throw unavailable;
            }
        }
        String studentName = classroom.getStudents().stream().filter(student -> Objects.equals(student.userId(), studentId))
                .map(Classroom.Student::displayName).findFirst().orElse("Student");
        var studentSubmissions = submissions(classId, teacherId).stream().filter(row -> Objects.equals(studentId, row.studentId())
                && (allocationId == null || Objects.equals(allocationId, row.allocationId()))).toList();
        var currentActivities = new HashMap<String, ClassRoadmapAllocationDtos.AllocationActivity>();
        for (var allocation : allocationsForStudent) for (var activity : learningItems(allocation))
            currentActivities.put(allocation.getId() + "|" + activity.logicalActivityId(), activity);
        var activityHistory = new ArrayList<StudentActivity>();
        if (!allocationsForStudent.isEmpty()) {
            for (var attempt : mongo.find(Query.query(Criteria.where("allocationId").in(allocationsForStudent.stream()
                    .map(ClassRoadmapAllocation::getId).toList()).and("studentId").is(studentId)), QuizAttempt.class)) {
                String key = attempt.getAllocationId() + "|" + attempt.getLogicalActivityId();
                var activity = currentActivities.get(key);
                if (activity == null || activity.assetType() != AssetType.QUIZ || !Objects.equals(activity.assetId(), attempt.getAssetId())) continue;
                Instant recordedAt = attempt.getSubmittedAt() != null ? attempt.getSubmittedAt().toInstant(ZoneOffset.UTC)
                        : attempt.getStartedAt() != null ? attempt.getStartedAt().toInstant(ZoneOffset.UTC) : null;
                activityHistory.add(new StudentActivity(attempt.getId(), attempt.getAllocationId(), attempt.getLogicalActivityId(),
            "QUIZ", attempt.getQuiz() == null ? activity.title() : attempt.getQuiz().getTitle(),
                        attempt.getGradingStatus() == null ? (attempt.getSubmittedAt() == null ? "IN_PROGRESS" : "SUBMITTED") : attempt.getGradingStatus(),
                        attempt.getScore() == null ? null : attempt.getScore().toPlainString(), attempt.getAttemptNumber(),
                        recordedAt, attempt.getEffectiveDeadlineAt(), Boolean.TRUE.equals(attempt.getLate())));
            }
            for (var session : mongo.find(Query.query(Criteria.where("allocationId").in(allocationsForStudent.stream()
                    .map(ClassRoadmapAllocation::getId).toList()).and("studentId").is(studentId)), FlashcardStudySession.class)) {
                String key = session.getAllocationId() + "|" + session.getLogicalActivityId();
                var activity = currentActivities.get(key);
                if (activity == null || activity.assetType() != AssetType.FLASHCARD || !Objects.equals(activity.assetId(), session.getSetId())) continue;
                Instant recordedAt = session.getCompletedAt() != null ? session.getCompletedAt().toInstant(ZoneOffset.UTC)
                        : session.getStartedAt() != null ? session.getStartedAt().toInstant(ZoneOffset.UTC) : null;
                activityHistory.add(new StudentActivity(session.getId(), session.getAllocationId(), session.getLogicalActivityId(),
                        "FLASHCARD", session.getSetSnapshot() == null ? activity.title() : session.getSetSnapshot().getTitle(),
                        session.getStatus() == null ? "IN_PROGRESS" : session.getStatus().name(), null, null,
                        recordedAt, session.getEffectiveDeadlineAt(), Boolean.TRUE.equals(session.getLate())));
            }
        }
        studentSubmissions.stream().filter(row -> row.submissionId() != null).forEach(row -> activityHistory.add(new StudentActivity(
                row.submissionId(), row.allocationId(), row.logicalActivityId(), "ASSIGNMENT", row.title(), row.status(),
                row.grade() == null ? null : row.grade().toString(), row.round(), row.submittedAt(), row.deadlineAt(), row.late())));
        if (!allocationsForStudent.isEmpty()) {
            var resourceQuery = Query.query(Criteria.where("allocationId").in(allocationsForStudent.stream()
                    .map(ClassRoadmapAllocation::getId).toList()).and("userId").is(studentId));
            for (var state : mongo.find(resourceQuery, ResourceStudyState.class)) {
                String title = currentResources.get(state.getAllocationId() + "|" + state.getResourceId());
                if (title == null) continue;
                activityHistory.add(new StudentActivity(state.getId(), state.getAllocationId(), null,
                        "RESOURCE", title, state.getCompletedAt() == null ? "IN_PROGRESS" : "COMPLETED", null, null,
                        state.getCompletedAt() == null ? state.getOpenedAt() : state.getCompletedAt(), null, false));
            }
        }
        activityHistory.sort(Comparator.comparing(StudentActivity::recordedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        return new StudentLearningDetail(studentId, studentName, roadmaps, studentSubmissions, activityHistory);
    }

    /** Teacher-only class queue. Missing rows are calculated from current allocation deadlines and are never persisted. */
    public List<ClassSubmissionRow> submissions(String classId, String teacherId) {
        Classroom classroom = mongo.findById(classId, Classroom.class);
        if (classroom == null || !Objects.equals(classroom.getOwnerId(), teacherId))
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        var allocationsForClass = mongo.find(Query.query(Criteria.where("classId").is(classId)), ClassRoadmapAllocation.class);
        if (allocationsForClass.isEmpty()) return List.of();
        var allocationById = allocationsForClass.stream().collect(Collectors.toMap(ClassRoadmapAllocation::getId, Function.identity()));
        var activeStudents = classroom.getStudents() == null ? List.<Classroom.Student>of() : classroom.getStudents();
        var result = new ArrayList<ClassSubmissionRow>();
        var existing = new HashSet<String>();
        Instant now = Instant.now();
        var currentAssignments = new HashMap<String, ClassRoadmapAllocationDtos.AllocationActivity>();
        var roadmapTitles = new HashMap<String, String>();
        for (var allocation : allocationsForClass) {
            if (allocation.getStartAt() != null && allocation.getStartAt().isAfter(now)) continue;
            try { roadmapTitles.computeIfAbsent(allocation.getRoadmapId(), id -> {
                var published = versions.getCurrent(id);
                return published == null || published.name() == null ? "Roadmap" : published.name();
            }); }
            catch (AppException unavailable) { if (unavailable.getErrorCode() != ErrorCode.ROADMAP_VERSION_NOT_FOUND) throw unavailable; }
            for (var activity : learningItems(allocation)) if (activity.assetType() == AssetType.ASSIGNMENT)
                currentAssignments.put(allocation.getId() + "|" + activity.logicalActivityId(), activity);
        }
        for (var submission : mongo.find(Query.query(Criteria.where("allocationId").in(allocationById.keySet())
                .and("isDeleted").ne(true)), AssignmentSubmission.class)) {
            var allocation = allocationById.get(submission.getAllocationId());
            var currentActivity = currentAssignments.get(submission.getAllocationId() + "|" + submission.getLogicalActivityId());
            if (allocation == null || allocation.getStartAt() != null && allocation.getStartAt().isAfter(now)
                    || currentActivity == null || !Objects.equals(currentActivity.assetId(), submission.getAssignmentId())
                    || !activeStudents.stream().anyMatch(student -> Objects.equals(student.userId(), submission.getStudentId()))
                    || !ClassAllocationAudience.includes(mongo, allocation, classroom, submission.getStudentId())) continue;
            Instant submittedAt = submission.getSubmittedAt() == null ? null : submission.getSubmittedAt().toInstant();
            Instant deadline = submission.getEffectiveDeadlineAt();
            boolean late = Boolean.TRUE.equals(submission.getLate()) || (submittedAt != null && deadline != null && submittedAt.isAfter(deadline));
            existing.add(submission.getStudentId() + "|" + submission.getAllocationId() + "|" + submission.getAssignmentId() + "|" + submission.getLogicalActivityId());
            result.add(new ClassSubmissionRow(submission.getId(), submission.getStudentId(), submission.getStudentName(),
                    allocation.getId(), allocation.getRoadmapId(), roadmapTitles.getOrDefault(allocation.getRoadmapId(), "Roadmap"), submission.getLogicalActivityId(), submission.getAssignmentId(),
                    submission.getAssignmentTitleSnapshot(), submission.getSubmissionRound(), submittedAt, deadline,
                    submission.getStatus() == null ? "SUBMITTED" : submission.getStatus().name(), submission.getGrade(), late, false));
        }
        for (var allocation : allocationsForClass) {
            if (allocation.getStartAt() != null && allocation.getStartAt().isAfter(now)) continue;
            for (var activity : learningItems(allocation)) {
                if (activity.assetType() != AssetType.ASSIGNMENT || activity.effectiveDeadlineAt() == null) continue;
                for (var student : activeStudents) {
                    if (!ClassAllocationAudience.includes(mongo, allocation, classroom, student.userId())) continue;
                    String key = student.userId() + "|" + allocation.getId() + "|" + activity.assetId() + "|" + activity.logicalActivityId();
                    if (existing.contains(key)) continue;
                    boolean missing = activity.effectiveDeadlineAt() != null && !activity.effectiveDeadlineAt().isAfter(now);
                    result.add(new ClassSubmissionRow(null, student.userId(), student.displayName(), allocation.getId(),
                            allocation.getRoadmapId(), roadmapTitles.getOrDefault(allocation.getRoadmapId(), "Roadmap"), activity.logicalActivityId(), activity.assetId(), activity.title(), null,
                            null, activity.effectiveDeadlineAt(), missing ? "MISSING" : "OPEN", null, false, missing));
                }
            }
        }
        return result.stream().sorted(Comparator.comparing(ClassSubmissionRow::deadlineAt,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(ClassSubmissionRow::submittedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ClassSubmissionRow::studentName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))).toList();
    }

    public List<LeaderboardEntry> leaderboard(String classId, String callerId) {
        Classroom classroom = mongo.findById(classId, Classroom.class);
        boolean isOwner = classroom != null && Objects.equals(classroom.getOwnerId(), callerId);
        boolean isStudent = classroom != null && classroom.getStudents() != null
                && classroom.getStudents().stream().anyMatch(student -> Objects.equals(student.userId(), callerId));
        if (!isOwner && !isStudent)
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        var roster = classroom.getStudents() == null ? List.<Classroom.Student>of() : classroom.getStudents();
        if (roster.isEmpty()) return List.of();
        Map<String, Set<String>> nodesByStudent = new LinkedHashMap<>(), completedNodesByStudent = new HashMap<>();
        Map<String, Set<String>> quizzesByStudent = new HashMap<>(), assignmentsByStudent = new HashMap<>(), dueByStudent = new HashMap<>(), onTimeByStudent = new HashMap<>();
        Map<String, BigDecimal> quizScoreByStudentActivity = new HashMap<>(), assignmentScoreByStudentActivity = new HashMap<>();
        Map<String, Instant> quizSubmittedAt = new HashMap<>();
        roster.forEach(student -> { nodesByStudent.put(student.userId(), new HashSet<>()); completedNodesByStudent.put(student.userId(), new HashSet<>()); quizzesByStudent.put(student.userId(), new HashSet<>()); assignmentsByStudent.put(student.userId(), new HashSet<>()); dueByStudent.put(student.userId(), new HashSet<>()); onTimeByStudent.put(student.userId(), new HashSet<>()); });
        Instant now = Instant.now();
        var classAllocations = mongo.find(Query.query(Criteria.where("classId").is(classId)), ClassRoadmapAllocation.class).stream()
                .filter(allocation -> allocation.getStartAt() == null || !allocation.getStartAt().isAfter(now)).toList();
        Map<String, ClassRoadmapAllocation> allocationById = classAllocations.stream()
                .collect(Collectors.toMap(ClassRoadmapAllocation::getId, Function.identity()));
        Map<String, Set<String>> nodesByAllocation = new HashMap<>();
        Map<String, ClassRoadmapAllocationDtos.AllocationActivity> activitiesByKey = new HashMap<>();
        Map<String, String> versionByAllocation = new HashMap<>();
        Map<String, com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse> publishedByRoadmap = new HashMap<>();
        for (var allocation : classAllocations) {
            versionByAllocation.put(allocation.getId(), allocation.getRoadmapVersionId());
            var recipients = ClassAllocationAudience.recipients(mongo, allocation, classroom).stream().map(Classroom.Student::userId).toList();
            var inventory = learningItems(allocation);
            inventory.forEach(activity -> activitiesByKey.put(allocation.getId() + "|" + activity.logicalActivityId(), activity));
            try { publishedByRoadmap.computeIfAbsent(allocation.getRoadmapId(), versions::getCurrent); }
            catch (AppException missingPublished) { if (missingPublished.getErrorCode() != ErrorCode.ROADMAP_VERSION_NOT_FOUND) throw missingPublished; }
            var published = publishedByRoadmap.get(allocation.getRoadmapId());
            Set<String> nodeIds = published == null || published.nodes() == null ? Set.of() : published.nodes().stream()
                    .filter(node -> node.getNodeType() == ENodeType.TOPIC_NODE && node.getNodeId() != null)
                    .map(com.techmap.roadmap.entity.Node::getNodeId).collect(Collectors.toSet());
            nodesByAllocation.put(allocation.getId(), nodeIds);
            for (String studentId : recipients) {
                if (!nodesByStudent.containsKey(studentId)) continue;
                nodeIds.forEach(node -> nodesByStudent.get(studentId).add(allocation.getId() + "|" + node));
                for (var activity : inventory) {
                    String key = allocation.getId() + "|" + activity.logicalActivityId();
                    if (activity.assetType() == AssetType.QUIZ) quizzesByStudent.get(studentId).add(key);
                    if (activity.assetType() == AssetType.ASSIGNMENT) assignmentsByStudent.get(studentId).add(key);
                    if (activity.required() && (activity.assetType() == AssetType.ASSIGNMENT || activity.assetType() == AssetType.QUIZ
                            || activity.assetType() == AssetType.FLASHCARD)
                            && activity.effectiveDeadlineAt() != null && !activity.effectiveDeadlineAt().isAfter(now))
                        dueByStudent.get(studentId).add(key);
                }
            }
        }
        var allocationIds = new ArrayList<>(allocationById.keySet());
        if (!allocationIds.isEmpty()) {
            var trackingQuery = Query.query(Criteria.where("allocationId").in(allocationIds).and("trackingStatus").is(ENodeStatus.DONE));
            trackingQuery.fields().include("allocationId", "roadmapVersionId", "userId", "nodeId");
            for (var tracking : mongo.find(trackingQuery, NodeProgressTracking.class)) {
                Set<String> studentNodes = nodesByStudent.get(tracking.getUserId());
                if (studentNodes != null && Objects.equals(tracking.getRoadmapVersionId(), versionByAllocation.get(tracking.getAllocationId()))
                        && nodesByAllocation.getOrDefault(tracking.getAllocationId(), Set.of()).contains(tracking.getNodeId()))
                    completedNodesByStudent.get(tracking.getUserId()).add(tracking.getAllocationId() + "|" + tracking.getNodeId());
            }
            for (var attempt : mongo.find(Query.query(Criteria.where("allocationId").in(allocationIds)), QuizAttempt.class)) {
                String studentId = attempt.getStudentId();
                String activityKey = attempt.getAllocationId() + "|" + attempt.getLogicalActivityId();
                String key = studentId + "|" + activityKey;
                var currentActivity = activitiesByKey.get(activityKey);
                if (!quizzesByStudent.getOrDefault(studentId, Set.of()).contains(activityKey) || currentActivity == null
                        || currentActivity.assetType() != AssetType.QUIZ || !Objects.equals(currentActivity.assetId(), attempt.getAssetId())) continue;
                if (attempt.getSubmittedAt() != null) {
                    Instant submitted = attempt.getSubmittedAt().toInstant(ZoneOffset.UTC);
                    quizSubmittedAt.merge(key, submitted, (a, b) -> a.isBefore(b) ? a : b);
                }
                if ("SUBMITTED".equals(attempt.getGradingStatus()) && attempt.getScore() != null)
                    quizScoreByStudentActivity.merge(key, attempt.getScore(), BigDecimal::max);
            }
            for (var session : mongo.find(Query.query(Criteria.where("allocationId").in(allocationIds)), FlashcardStudySession.class)) {
                String studentId = session.getStudentId();
                String activityKey = session.getAllocationId() + "|" + session.getLogicalActivityId();
                if (!dueByStudent.getOrDefault(studentId, Set.of()).contains(activityKey)) continue;
                var activity = activitiesByKey.get(activityKey);
                if (activity == null || activity.assetType() != AssetType.FLASHCARD || !Objects.equals(activity.assetId(), session.getSetId())) continue;
                Instant completedAt = session.getCompletedAt() == null ? null : session.getCompletedAt().toInstant(ZoneOffset.UTC);
                if (completedAt != null && !completedAt.isAfter(activity.effectiveDeadlineAt())) onTimeByStudent.get(studentId).add(activityKey);
            }
            for (var item : roster) for (String activityKey : quizzesByStudent.get(item.userId())) {
                Instant due = activitiesByKey.get(activityKey).effectiveDeadlineAt();
                Instant submitted = quizSubmittedAt.get(item.userId() + "|" + activityKey);
                if (due != null && !due.isAfter(now) && submitted != null && !submitted.isAfter(due)) onTimeByStudent.get(item.userId()).add(activityKey);
            }
        }
        var assignmentRows = submissions(classId, classroom.getOwnerId());
        var latestAssignment = new HashMap<String, ClassSubmissionRow>();
        for (var row : assignmentRows) {
            String key = row.studentId() + "|" + row.allocationId() + "|" + row.logicalActivityId();
            if (row.submissionId() != null) latestAssignment.merge(key, row, (old, next) ->
                    Integer.compare(Objects.requireNonNullElse(old.round(), 0), Objects.requireNonNullElse(next.round(), 0)) <= 0 ? next : old);
            if (row.submittedAt() != null) {
                String activityKey = row.allocationId() + "|" + row.logicalActivityId();
                Instant due = activitiesByKey.get(activityKey) == null ? null : activitiesByKey.get(activityKey).effectiveDeadlineAt();
                if (due != null && dueByStudent.getOrDefault(row.studentId(), Set.of()).contains(activityKey) && !row.submittedAt().isAfter(due))
                    onTimeByStudent.get(row.studentId()).add(activityKey);
            }
        }
        for (var entry : latestAssignment.entrySet()) {
            var row = entry.getValue();
            if ("GRADED".equals(row.status()) && row.grade() != null)
                assignmentScoreByStudentActivity.put(row.studentId() + "|" + row.allocationId() + "|" + row.logicalActivityId(), BigDecimal.valueOf(row.grade()));
        }
        boolean hasProgress = nodesByStudent.values().stream().anyMatch(value -> !value.isEmpty());
        boolean hasQuiz = quizzesByStudent.values().stream().anyMatch(value -> !value.isEmpty());
        boolean hasAssignment = assignmentsByStudent.values().stream().anyMatch(value -> !value.isEmpty());
        boolean hasOnTime = dueByStudent.values().stream().anyMatch(value -> !value.isEmpty());
        int totalWeight = (hasProgress ? 40 : 0) + (hasQuiz ? 30 : 0) + (hasAssignment ? 20 : 0) + (hasOnTime ? 10 : 0);
        if (totalWeight == 0) return roster.stream().map(student -> new LeaderboardEntry(student.userId(), student.displayName(), null,
                null, true, null, null, null, null)).toList();
        var entries = new ArrayList<LeaderboardEntry>();
        for (var student : roster) {
            String id = student.userId();
            BigDecimal progress = nodesByStudent.get(id).isEmpty() ? null : ratio(completedNodesByStudent.get(id).size(), nodesByStudent.get(id).size());
            BigDecimal quiz = averageFor(id, quizzesByStudent.get(id), quizScoreByStudentActivity);
            BigDecimal assignment = averageFor(id, assignmentsByStudent.get(id), assignmentScoreByStudentActivity);
            Set<String> due = dueByStudent.get(id);
            BigDecimal onTime = due.isEmpty() ? null : ratio(onTimeByStudent.get(id).size(), due.size());
            boolean provisional = hasProgress && progress == null || hasQuiz && quiz == null || hasAssignment && assignment == null || hasOnTime && onTime == null;
            BigDecimal weighted = BigDecimal.ZERO;
            if (progress != null) weighted = weighted.add(progress.multiply(BigDecimal.valueOf(40)));
            if (quiz != null) weighted = weighted.add(quiz.multiply(BigDecimal.valueOf(30)));
            if (assignment != null) weighted = weighted.add(assignment.multiply(BigDecimal.valueOf(20)));
            if (onTime != null) weighted = weighted.add(onTime.multiply(BigDecimal.valueOf(10)));
            entries.add(new LeaderboardEntry(id, student.displayName(), null,
                    weighted.divide(BigDecimal.valueOf(totalWeight), 2, RoundingMode.HALF_UP), provisional, progress, quiz, assignment, onTime));
        }
        var ranked = entries.stream().filter(entry -> !entry.provisional()).sorted(Comparator.comparing(LeaderboardEntry::score).reversed()).toList();
        var ranks = new HashMap<String, Integer>(); BigDecimal previous = null; int rank = 0;
        for (int index = 0; index < ranked.size(); index++) {
            BigDecimal score = ranked.get(index).score().setScale(2, RoundingMode.HALF_UP);
            if (previous == null || score.compareTo(previous) != 0) rank = index + 1;
            ranks.put(ranked.get(index).studentId(), rank); previous = score;
        }
        return entries.stream().map(entry -> new LeaderboardEntry(entry.studentId(), entry.displayName(), ranks.get(entry.studentId()),
                entry.score(), entry.provisional(), entry.learningProgress(), entry.quizPerformance(), entry.assignmentPerformance(), entry.onTimeCompletion())).toList();
    }

    private BigDecimal ratio(long numerator, long denominator) {
        return BigDecimal.valueOf(numerator).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal averageFor(String studentId, Set<String> applicable, Map<String, BigDecimal> scores) {
        if (applicable.isEmpty()) return null;
        var values = applicable.stream().map(key -> scores.get(studentId + "|" + key)).toList();
        if (values.stream().anyMatch(Objects::isNull)) return null;
        return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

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
