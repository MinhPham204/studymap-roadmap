package com.techmap.classes;

import com.techmap.learning.entity.*;
import com.techmap.learning.enums.ESubmissionStatus;
import com.techmap.roadmap.enums.ENodeType;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;

@Service
public class StudyProgressService {
    public record ManualTracking(String nodeId, com.techmap.roadmap.enums.ENodeStatus trackingStatus) {}

    public List<ManualTracking> tracking(String classId, String allocationId, String versionId, String userId) {
        var a = allocations.access(classId, allocationId, userId, true);
        if (!a.getVersionContents().containsKey(versionId)) denied();
        return mongo.find(manualTrackingQuery(a, versionId, userId), com.techmap.roadmap.entity.NodeProgressTracking.class)
                .stream().map(p -> new ManualTracking(p.getNodeId(), p.getTrackingStatus())).toList();
    }

    public ManualTracking track(String classId, String allocationId, String versionId, String nodeId,
                                com.techmap.roadmap.enums.ENodeStatus status, String userId) {
        var a = allocations.access(classId, allocationId, userId, true);
        if (!Objects.equals(a.getVersionId(), versionId) || status == null) denied();
        var publication = versions.require(versionId);
        if (!Objects.equals(publication.getRoadmapId(), a.getRoadmapId()) || publication.getNodes().stream()
                .noneMatch(n -> Objects.equals(n.getNodeId(), nodeId) && n.getNodeType() != ENodeType.NO_TOPIC_NODE)) denied();
        var query = manualTrackingQuery(a, versionId, userId).addCriteria(Criteria.where("nodeId").is(nodeId));
        mongo.upsert(query, new Update().set("trackingStatus", status).setOnInsert("roadmapId", a.getRoadmapId()),
                com.techmap.roadmap.entity.NodeProgressTracking.class);
        return new ManualTracking(nodeId, status);
    }

    private Query manualTrackingQuery(ClassAllocation a, String versionId, String userId) {
        return Query.query(Criteria.where("allocationId").is(a.getId()).and("roadmapVersionId").is(versionId)
                .and("userId").is(userId));
    }
    private final MongoTemplate mongo;
    private final ClassAllocationService allocations;
    private final PublishedVersionService versions;
    private final StudyPlanService plans;
    private final StudyEvidenceService evidence;
    private final ClassService classes;
    private final Clock clock;
    @Autowired
    public StudyProgressService(MongoTemplate mongo, ClassAllocationService allocations, PublishedVersionService versions,
                                StudyPlanService plans, StudyEvidenceService evidence, ClassService classes) {
        this(mongo, allocations, versions, plans, evidence, classes, Clock.systemUTC());
    }
    StudyProgressService(MongoTemplate mongo, ClassAllocationService allocations, PublishedVersionService versions,
                         StudyPlanService plans, StudyEvidenceService evidence, ClassService classes, Clock clock) {
        this.mongo = mongo; this.allocations = allocations; this.versions = versions; this.plans = plans;
        this.evidence = evidence; this.classes = classes; this.clock = clock;
    }
    public record ActivityState(StudyPlan.Activity activity, boolean satisfied, boolean pendingGrading, boolean rejected,
                                Double score, Instant completedAt, StudyEvidenceService.Evidence evidence) {}
    public record NodeState(String nodeId, String label, boolean completed, String status, List<String> missing,
                            List<ActivityState> activities, Instant deadline, Instant completedAt,
                            Instant lastActiveAt, long activeMillis, boolean abandoned) {}
    public record Progress(String classId, String allocationId, String versionId, String studentId, boolean configured,
                           int totalNodes, int completedNodes, double percent, long activeMillis, Instant lastActiveAt,
                           List<NodeState> nodes, List<ActivityState> activities) {}

    public Progress get(String classId, String allocationId, String versionId, String studentId, String viewerId) {
        var c = classes.detail(classId, viewerId);
        if (!viewerId.equals(studentId) && !c.owner()) denied();
        if (c.students().stream().noneMatch(s -> s.userId().equals(studentId))) denied();
        var a = allocations.access(classId, allocationId, studentId, !c.owner());
        if (!a.getVersionContents().containsKey(versionId)) denied();
        return calculate(a, versionId, studentId);
    }

    public Progress calculate(ClassAllocation a, String versionId, String studentId) {
        var plan = plans.resolve(a, versionId); var v = versions.require(versionId);
        var scope = new LearningScope(a.getClassId(), a.getId(), versionId, "");
        var quizzes = mongo.find(Query.query(Criteria.where("quiz.scope.allocationId").is(a.getId()).and("quiz.scope.versionId").is(versionId)
                .and("student_id").is(studentId).and("deleted").ne(true)), QuizAttempt.class);
        var assignments = mongo.find(Query.query(Criteria.where("scope.allocationId").is(a.getId()).and("scope.versionId").is(versionId)
                .and("student_id").is(studentId).and("is_deleted").ne(true)), AssignmentSubmission.class);
        var sessions = mongo.find(Query.query(Criteria.where("scope.allocationId").is(a.getId()).and("scope.versionId").is(versionId)
                .and("student_id").is(studentId).and("deleted").ne(true)), FlashcardStudySession.class);
        var events = evidence.events(a.getId(), versionId, studentId);
        var states = new ArrayList<ActivityState>();
        for (var activity : plan.getActivities()) {
            boolean satisfied = false, pending = false, rejected = false; Double score = null; Instant completedAt = null;
            StudyEvidenceService.Evidence resource = null;
            if (activity.kind().equals("QUIZ")) {
                var attempts = quizzes.stream().filter(q -> activity.key().equals("QUIZ:" + q.getQuiz().getScope().contentId()) && q.getSubmittedAt() != null).toList();
                score = attempts.stream().map(QuizAttempt::getScore).filter(Objects::nonNull).mapToDouble(java.math.BigDecimal::doubleValue).max().stream().boxed().findFirst().orElse(null);
                completedAt = attempts.stream().filter(q -> q.getScore() != null && q.getScore().doubleValue() >= 50)
                        .map(q -> instant(q.getSubmittedAt())).min(Instant::compareTo).orElse(null);
                satisfied = completedAt != null;
            } else if (activity.kind().equals("ASSIGNMENT")) {
                var submission = assignments.stream().filter(s -> activity.key().equals("ASSIGNMENT:" + s.getScope().contentId())).findFirst().orElse(null);
                if (submission != null) {
                    rejected = submission.getStatus() == ESubmissionStatus.REJECTED;
                    satisfied = submission.getSubmittedAt() != null && !rejected;
                    pending = submission.getStatus() == ESubmissionStatus.PENDING || submission.getStatus() == ESubmissionStatus.SUBMITTED;
                    score = submission.getGrade() == null ? null : submission.getGrade().doubleValue();
                    if (satisfied) completedAt = submission.getSubmittedAt().toInstant();
                }
            } else if (activity.kind().equals("FLASHCARD")) {
                completedAt = sessions.stream().filter(s -> activity.key().equals("FLASHCARD:" + s.getScope().contentId()) && s.getCompletedAt() != null)
                        .map(s -> instant(s.getCompletedAt())).min(Instant::compareTo).orElse(null);
                satisfied = completedAt != null;
            } else {
                var resourceScope = new LearningScope(scope.classId(), scope.allocationId(), scope.versionId(), activity.key());
                resource = evidence.evidence(resourceScope, activity, studentId); satisfied = resource.satisfied();
                if (satisfied) completedAt = activity.kind().equals("DOCUMENT") ? resource.confirmedAt() : videoCompletedAt(events, activity);
            }
            states.add(new ActivityState(activity, satisfied, pending, rejected, score, completedAt, resource));
        }
        var nodes = new ArrayList<NodeState>();
        for (var n : v.getNodes()) {
            if (n.getNodeType() == ENodeType.NO_TOPIC_NODE) continue;
            var nodeActivities = states.stream().filter(s -> Objects.equals(s.activity().nodeId(), n.getNodeId())).toList();
            if (nodeActivities.isEmpty()) continue;
            var missing = nodeActivities.stream().filter(s -> s.activity().required() && !s.satisfied()).map(s -> s.activity().key()).toList();
            boolean completed = plan.isConfigured() && missing.isEmpty();
            Instant completedAt = completed ? nodeActivities.stream().filter(s -> s.activity().required()).map(ActivityState::completedAt)
                    .filter(Objects::nonNull).max(Instant::compareTo).orElse(plan.getConfiguredAt()) : null;
            var deadline = allocations.effectiveDeadline(a, n.getNodeId());
            Instant lastActive = lastActivity(events.stream().filter(e -> Objects.equals(e.getNodeId(), n.getNodeId())).map(StudyEvent::getReceivedAt).toList(), nodeActivities, quizzes, assignments, sessions);
            boolean late = deadline != null && (completedAt != null ? completedAt.isAfter(deadline) : clock.instant().isAfter(deadline));
            boolean pending = nodeActivities.stream().anyMatch(ActivityState::pendingGrading);
            String status = !plan.isConfigured() ? "UNCONFIGURED" : completed ? (late ? "COMPLETED_LATE" : "COMPLETED")
                    : late ? "OVERDUE" : pending ? "PENDING_GRADING" : lastActive == null ? "NOT_STARTED" : "IN_PROGRESS";
            long millis = events.stream().filter(e -> Objects.equals(e.getNodeId(), n.getNodeId())).mapToLong(StudyEvent::getCreditedMillis).sum();
            nodes.add(new NodeState(n.getNodeId(), n.getLabel(), completed, status, missing, nodeActivities, deadline, completedAt,
                    lastActive, millis, plan.isConfigured() && !completed && lastActive != null && !clock.instant().isBefore(lastActive.plus(Duration.ofDays(3)))));
        }
        int total = nodes.size(), done = (int) nodes.stream().filter(NodeState::completed).count();
        var latest = nodes.stream().map(NodeState::lastActiveAt).filter(Objects::nonNull).max(Instant::compareTo).orElse(null);
        return new Progress(a.getClassId(), a.getId(), versionId, studentId, plan.isConfigured(), total, done,
                total == 0 ? 0 : done * 100.0 / total, events.stream().mapToLong(StudyEvent::getCreditedMillis).sum(), latest, nodes, states);
    }

    private Instant videoCompletedAt(List<StudyEvent> events, StudyPlan.Activity activity) {
        var ranges = new ArrayList<double[]>();
        for (var e : events.stream().filter(e -> e.getScope().contentId().equals(activity.key()) && e.getRangeStart() != null).sorted(Comparator.comparing(StudyEvent::getReceivedAt)).toList()) {
            ranges.add(new double[] {e.getRangeStart(), e.getRangeEnd()});
            if (StudyEvidenceService.union(ranges) * 3 + 1e-6 >= activity.durationSeconds() * 2) return e.getReceivedAt();
        }
        return null;
    }

    private Instant lastActivity(List<Instant> times, List<ActivityState> nodeActivities, List<QuizAttempt> quizzes,
                                 List<AssignmentSubmission> submissions, List<FlashcardStudySession> sessions) {
        var all = new ArrayList<>(times); var keys = nodeActivities.stream().map(s -> s.activity().key()).toList();
        quizzes.stream().filter(q -> keys.contains("QUIZ:" + q.getQuiz().getScope().contentId())).forEach(q -> {
            all.add(instant(q.getStartedAt())); if (!Boolean.TRUE.equals(q.getAutoSubmitted())) all.add(instant(q.getSubmittedAt()));
        });
        submissions.stream().filter(s -> keys.contains("ASSIGNMENT:" + s.getScope().contentId())).forEach(s -> all.add(s.getSubmittedAt() == null ? null : s.getSubmittedAt().toInstant()));
        sessions.stream().filter(s -> keys.contains("FLASHCARD:" + s.getScope().contentId())).forEach(s -> {
            all.add(instant(s.getStartedAt())); all.add(instant(s.getCompletedAt())); s.getProgress().forEach(p -> all.add(instant(p.getLastReviewedAt())));
        });
        return all.stream().filter(Objects::nonNull).max(Instant::compareTo).orElse(null);
    }
    private Instant instant(LocalDateTime value) { return value == null ? null : value.atZone(ZoneId.systemDefault()).toInstant(); }
    private void denied() { throw new AppException(ErrorCode.FORBIDDEN); }
}
