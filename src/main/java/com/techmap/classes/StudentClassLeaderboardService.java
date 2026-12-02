package com.techmap.classes;

import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.enums.ESubmissionStatus;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.enums.ENodeType;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class StudentClassLeaderboardService {
    public enum Mode { PROGRESS, PERFORMANCE, ON_TIME }
    public record Result(Mode mode, Integer rank, int participants, BigDecimal value,
                         long completed, long total, boolean provisional, String state) {}
    private record ActivityKey(String allocationId, String logicalActivityId) {}
    private record TopicKey(String allocationId, String roadmapId, String versionId, String nodeId) {}
    private record Metric(String studentId, BigDecimal value, long completed, long total, boolean provisional) {}

    private final MongoTemplate mongo;
    private final ClassRoadmapAllocationService allocations;
    private final RoadmapVersionService versions;

    public Result get(String classId, String studentId, Mode mode) {
        if (mode == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        Classroom classroom = mongo.findById(classId, Classroom.class);
        if (classroom == null || classroom.getStudents() == null || classroom.getStudents().stream()
                .noneMatch(student -> Objects.equals(student.userId(), studentId))) throw new AppException(ErrorCode.FORBIDDEN);
        if (!Boolean.TRUE.equals(classroom.getStudentLeaderboardEnabled())) throw new AppException(ErrorCode.FORBIDDEN);

        var allAllocations = mongo.find(Query.query(Criteria.where("classId").is(classId)), ClassRoadmapAllocation.class);
        Map<String, Set<String>> allocationIdsByStudent = new LinkedHashMap<>();
        Map<String, ClassRoadmapAllocation> byId = allAllocations.stream().collect(Collectors.toMap(
                ClassRoadmapAllocation::getId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        for (var allocation : allAllocations) {
            for (var member : ClassAllocationAudience.recipients(mongo, allocation, classroom)) {
                allocationIdsByStudent.computeIfAbsent(member.userId(), ignored -> new TreeSet<>()).add(allocation.getId());
            }
        }
        Set<String> studentScope = allocationIdsByStudent.getOrDefault(studentId, Set.of());
        List<String> scopeStudents = allocationIdsByStudent.entrySet().stream()
                .filter(entry -> entry.getValue().equals(studentScope)).map(Map.Entry::getKey).sorted().toList();
        if (studentScope.isEmpty() || scopeStudents.isEmpty()) return empty(mode, "NO_SCOPE");

        List<ClassRoadmapAllocation> scopedAllocations = studentScope.stream().map(byId::get).filter(Objects::nonNull).toList();
        return switch (mode) {
            case PROGRESS -> progress(mode, studentId, scopeStudents, scopedAllocations);
            case PERFORMANCE -> performance(mode, studentId, scopeStudents, scopedAllocations);
            case ON_TIME -> onTime(mode, studentId, scopeStudents, scopedAllocations);
        };
    }

    private Result progress(Mode mode, String currentStudent, List<String> students,
                           List<ClassRoadmapAllocation> scopedAllocations) {
        Map<String, Set<TopicKey>> topicsByStudent = new HashMap<>();
        Set<String> allocationIds = new LinkedHashSet<>();
        for (var allocation : scopedAllocations) {
            allocationIds.add(allocation.getId());
            var published = versions.getCurrent(allocation.getRoadmapId());
            if (published.nodes() == null) continue;
            for (var node : published.nodes()) if (node.getNodeType() == ENodeType.TOPIC_NODE && node.getNodeId() != null) {
                TopicKey topic = new TopicKey(allocation.getId(), allocation.getRoadmapId(), allocation.getRoadmapVersionId(), node.getNodeId());
                for (String student : students) topicsByStudent.computeIfAbsent(student, ignored -> new HashSet<>()).add(topic);
            }
        }
        var tracking = mongo.find(Query.query(Criteria.where("allocationId").in(allocationIds).and("userId").in(students)
                .and("trackingStatus").is(ENodeStatus.DONE)), NodeProgressTracking.class);
        Map<String, Set<TopicKey>> doneByStudent = new HashMap<>();
        for (var item : tracking) {
            var topic = new TopicKey(item.getAllocationId(), item.getRoadmapId(), item.getRoadmapVersionId(), item.getNodeId());
            if (topicsByStudent.getOrDefault(item.getUserId(), Set.of()).contains(topic))
                doneByStudent.computeIfAbsent(item.getUserId(), ignored -> new HashSet<>()).add(topic);
        }
        List<Metric> metrics = new ArrayList<>();
        for (String student : students) {
            long total = topicsByStudent.getOrDefault(student, Set.of()).size();
            long completed = doneByStudent.getOrDefault(student, Set.of()).size();
            metrics.add(new Metric(student, percent(completed, total), completed, total, false));
        }
        return ranked(mode, currentStudent, metrics);
    }

    private Result performance(Mode mode, String currentStudent, List<String> students,
                               List<ClassRoadmapAllocation> scopedAllocations) {
        Map<ActivityKey, ClassRoadmapAllocationDtos.AllocationActivity> required = new LinkedHashMap<>();
        Set<String> allocationIds = new LinkedHashSet<>();
        for (var allocation : scopedAllocations) {
            allocationIds.add(allocation.getId());
            for (var item : allocations.learningInventory(allocation)) if (item.required()
                    && (item.assetType() == com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ
                    || item.assetType() == com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.ASSIGNMENT)) {
                required.put(new ActivityKey(allocation.getId(), item.logicalActivityId()), item);
            }
        }
        if (required.isEmpty()) return empty(mode, "NO_ELIGIBLE_WORK");
        Map<String, Map<ActivityKey, BigDecimal>> grades = new HashMap<>();
        Map<String, Map<ActivityKey, Integer>> rounds = new HashMap<>();
        var quizAttempts = mongo.find(Query.query(Criteria.where("allocationId").in(allocationIds).and("studentId").in(students)
                .and("deleted").ne(true)), QuizAttempt.class);
        for (var attempt : quizAttempts) {
            ActivityKey key = new ActivityKey(attempt.getAllocationId(), attempt.getLogicalActivityId());
            if (!required.containsKey(key) || attempt.getSubmittedAt() == null || attempt.getScore() == null
                    || !"SUBMITTED".equals(attempt.getGradingStatus())) continue;
            grades.computeIfAbsent(attempt.getStudentId(), ignored -> new HashMap<>()).merge(key, attempt.getScore(), BigDecimal::max);
        }
        var submissions = mongo.find(Query.query(Criteria.where("allocationId").in(allocationIds).and("studentId").in(students)
                .and("isDeleted").ne(true)), AssignmentSubmission.class);
        for (var submission : submissions) {
            ActivityKey key = new ActivityKey(submission.getAllocationId(), submission.getLogicalActivityId());
            if (!required.containsKey(key) || submission.getStatus() != ESubmissionStatus.GRADED || submission.getGrade() == null) continue;
            Integer previousRound = rounds.computeIfAbsent(submission.getStudentId(), ignored -> new HashMap<>()).get(key);
            if (previousRound == null || submission.getSubmissionRound() != null && submission.getSubmissionRound() >= previousRound) {
                rounds.get(submission.getStudentId()).put(key, submission.getSubmissionRound() == null ? 0 : submission.getSubmissionRound());
                grades.computeIfAbsent(submission.getStudentId(), ignored -> new HashMap<>()).put(key, BigDecimal.valueOf(submission.getGrade()));
            }
        }
        List<Metric> metrics = new ArrayList<>();
        for (String student : students) {
            Map<ActivityKey, BigDecimal> currentGrades = grades.getOrDefault(student, Map.of());
            BigDecimal earned = currentGrades.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            long completed = currentGrades.size();
            boolean provisional = completed < required.size();
            metrics.add(new Metric(student, completed == 0 ? null : percent(earned, completed), completed, required.size(), provisional));
        }
        return ranked(mode, currentStudent, metrics);
    }

    private Result onTime(Mode mode, String currentStudent, List<String> students,
                          List<ClassRoadmapAllocation> scopedAllocations) {
        Map<ActivityKey, ClassRoadmapAllocationDtos.AllocationActivity> due = new LinkedHashMap<>();
        Set<String> allocationIds = new LinkedHashSet<>();
        Instant now = Instant.now();
        for (var allocation : scopedAllocations) {
            allocationIds.add(allocation.getId());
            for (var item : allocations.learningInventory(allocation)) if (item.required()
                    && (item.assetType() == com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ
                    || item.assetType() == com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.ASSIGNMENT)
                    && item.effectiveDeadlineAt() != null && !item.effectiveDeadlineAt().isAfter(now)) {
                due.put(new ActivityKey(allocation.getId(), item.logicalActivityId()), item);
            }
        }
        if (due.isEmpty()) return empty(mode, "NO_DUE_WORK");
        Map<String, Set<ActivityKey>> timely = new HashMap<>();
        var quizAttempts = mongo.find(Query.query(Criteria.where("allocationId").in(allocationIds).and("studentId").in(students)
                .and("deleted").ne(true)), QuizAttempt.class);
        for (var attempt : quizAttempts) {
            ActivityKey key = new ActivityKey(attempt.getAllocationId(), attempt.getLogicalActivityId());
            var obligation = due.get(key);
            if (obligation == null || attempt.getSubmittedAt() == null) continue;
            Instant submittedAt = attempt.getSubmittedAt().toInstant(ZoneOffset.UTC);
            if (!Boolean.TRUE.equals(attempt.getLate()) && !submittedAt.isAfter(obligation.effectiveDeadlineAt()))
                timely.computeIfAbsent(attempt.getStudentId(), ignored -> new HashSet<>()).add(key);
        }
        var submissions = mongo.find(Query.query(Criteria.where("allocationId").in(allocationIds).and("studentId").in(students)
                .and("isDeleted").ne(true)), AssignmentSubmission.class);
        for (var submission : submissions) {
            ActivityKey key = new ActivityKey(submission.getAllocationId(), submission.getLogicalActivityId());
            var obligation = due.get(key);
            if (obligation == null || submission.getSubmittedAt() == null) continue;
            Instant submittedAt = submission.getSubmittedAt().toInstant();
            if (!Boolean.TRUE.equals(submission.getLate()) && !submittedAt.isAfter(obligation.effectiveDeadlineAt()))
                timely.computeIfAbsent(submission.getStudentId(), ignored -> new HashSet<>()).add(key);
        }
        List<Metric> metrics = students.stream().map(student -> {
            long count = timely.getOrDefault(student, Set.of()).size();
            return new Metric(student, percent(count, due.size()), count, due.size(), false);
        }).toList();
        return ranked(mode, currentStudent, metrics);
    }

    private Result ranked(Mode mode, String currentStudent, List<Metric> metrics) {
        Metric current = metrics.stream().filter(metric -> metric.studentId().equals(currentStudent)).findFirst().orElse(null);
        if (current == null) return empty(mode, "NO_DATA");
        if (current.value() == null) return current.provisional()
                ? new Result(mode, null, (int) metrics.stream().filter(metric -> !metric.provisional() && metric.value() != null).count(),
                        null, current.completed(), current.total(), true, "PROVISIONAL")
                : empty(mode, "NO_DATA");
        if (current.provisional()) return new Result(mode, null, (int) metrics.stream().filter(metric -> !metric.provisional() && metric.value() != null).count(),
                current.value(), current.completed(), current.total(), true, "PROVISIONAL");
        var official = metrics.stream().filter(metric -> !metric.provisional() && metric.value() != null).toList();
        int rank = 1 + (int) official.stream().filter(metric -> metric.value().compareTo(current.value()) > 0).count();
        return new Result(mode, rank, official.size(), current.value(), current.completed(), current.total(), false, "RANKED");
    }

    private static BigDecimal percent(long completed, long total) {
        return total <= 0 ? null : percent(BigDecimal.valueOf(completed), total);
    }
    private static BigDecimal percent(BigDecimal completed, long total) {
        return total <= 0 ? null : completed.multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }
    private static Result empty(Mode mode, String state) { return new Result(mode, null, 0, null, 0, 0, false, state); }
}
