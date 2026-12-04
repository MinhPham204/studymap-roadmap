package com.techmap.learning.service;

import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.dto.response.ActivityResultHistoryItem;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class LearningActivityHistoryService {
    private final MongoTemplate mongo;
    private final ClassRoadmapAllocationService allocations;

    public List<ActivityResultHistoryItem> forTeacher(String classId, String allocationId,
            String logicalActivityId, String teacherId) {
        requireTeacher(classId, allocationId, teacherId);
        return query(allocationId, logicalActivityId, null);
    }

    public List<ActivityResultHistoryItem> forTeacher(String classId, String allocationId,
            String logicalActivityId, String studentId, String teacherId) {
        ClassRoadmapAllocation allocation = requireTeacher(classId, allocationId, teacherId);
        if (studentId != null) {
            ClassRoadmapAllocation membership = allocations.requireLearnerAllocation(allocationId, studentId);
            if (!Objects.equals(allocation.getClassId(), membership.getClassId()))
                throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        }
        return query(allocationId, logicalActivityId, studentId);
    }

    public List<ActivityResultHistoryItem> forStudent(String classId, String allocationId,
            String logicalActivityId, String studentId) {
        ClassRoadmapAllocation allocation = allocations.requireLearnerAllocation(allocationId, studentId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return query(allocationId, logicalActivityId, studentId);
    }

    private List<ActivityResultHistoryItem> query(String allocationId, String logicalActivityId, String studentId) {
        Criteria criteria = Criteria.where("allocationId").is(allocationId).and("logicalActivityId").is(logicalActivityId);
        if (studentId != null) criteria.and("studentId").is(studentId);
        List<ActivityResultHistoryItem> results = new ArrayList<>();
        mongo.find(Query.query(criteria), QuizAttempt.class).forEach(attempt -> {
            LocalDateTime recorded = attempt.getSubmittedAt() == null ? attempt.getStartedAt() : attempt.getSubmittedAt();
            results.add(new ActivityResultHistoryItem(attempt.getId(), "QUIZ", attempt.getAssetId(),
                    attempt.getQuiz() == null ? null : attempt.getQuiz().getTitle(),
                    attempt.getSubmittedAt() == null ? "IN_PROGRESS" : "SUBMITTED",
                    attempt.getScore() == null ? null : attempt.getScore().toPlainString(),
                    attempt.getStudentId(), attempt.getStudentName(), attempt.getAttemptNumber(),
                    recorded == null ? null : recorded.toInstant(ZoneOffset.UTC)));
        });
        mongo.find(Query.query(criteria), AssignmentSubmission.class).forEach(submission -> {
            Date recorded = submission.getSubmittedAt();
            results.add(new ActivityResultHistoryItem(submission.getId(), "ASSIGNMENT", submission.getAssetId(),
                    submission.getAssignmentTitleSnapshot(), submission.getStatus() == null ? null : submission.getStatus().name(),
                    submission.getGrade() == null ? null : submission.getGrade().toString(),
                    submission.getStudentId(), submission.getStudentName(), submission.getSubmissionRound(),
                    recorded == null ? null : recorded.toInstant()));
        });
        return results.stream().sorted(Comparator.comparing(ActivityResultHistoryItem::recordedAt,
                Comparator.nullsLast(Comparator.naturalOrder()))).toList();
    }

    private ClassRoadmapAllocation requireTeacher(String classId, String allocationId, String teacherId) {
        ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return allocation;
    }
}
