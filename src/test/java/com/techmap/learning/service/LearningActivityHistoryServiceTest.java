package com.techmap.learning.service;

import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class LearningActivityHistoryServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    private final LearningActivityHistoryService service = new LearningActivityHistoryService(mongo, allocations);

    @Test
    void returnsQuizAndAssignmentRoundsForTeacherWithinSelectedAllocation() {
        when(allocations.requireTeacherAllocation("a1", "t1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("a1").classId("c1").roadmapId("r1").build());
        QuizAttempt quiz = QuizAttempt.builder().allocationId("a1").logicalActivityId("activity-1")
                .assetId("quiz-old").quiz(com.techmap.learning.entity.Quiz.builder().title("Old quiz").build())
                .score(new BigDecimal("8.5")).attemptNumber(1).startedAt(LocalDateTime.parse("2026-10-01T10:00:00"))
                .submittedAt(LocalDateTime.parse("2026-10-01T10:20:00")).build();
        quiz.setId("attempt-1");
        AssignmentSubmission assignment = AssignmentSubmission.builder().allocationId("a1")
                .logicalActivityId("activity-1").assetId("assignment-new").assignmentTitleSnapshot("New assignment")
                .grade(9).submissionRound(2).submittedAt(Date.from(java.time.Instant.parse("2026-10-02T10:00:00Z"))).build();
        assignment.setId("submission-2");
        when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(QuizAttempt.class)))
                .thenReturn(List.of(quiz));
        when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(AssignmentSubmission.class)))
                .thenReturn(List.of(assignment));

        var history = service.forTeacher("c1", "a1", "activity-1", "t1");

        assertThat(history).hasSize(2);
        assertThat(history).extracting(item -> item.assetId()).containsExactly("quiz-old", "assignment-new");
        assertThat(history.get(0).title()).isEqualTo("Old quiz");
        assertThat(history.get(1).round()).isEqualTo(2);
        assertThat(history.get(0).score()).isEqualTo("8.5");
    }

    @Test
    void refusesTeacherAccessToAnotherClassAllocation() {
        when(allocations.requireTeacherAllocation("a1", "t1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("a1").classId("other-class").roadmapId("r1").build());
        assertThatThrownBy(() -> service.forTeacher("c1", "a1", "activity-1", "t1"))
                .isInstanceOf(AppException.class);
        verifyNoInteractions(mongo);
    }
}
