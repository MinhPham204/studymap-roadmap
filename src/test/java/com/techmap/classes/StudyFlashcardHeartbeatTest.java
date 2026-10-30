package com.techmap.classes;

import com.techmap.learning.entity.LearningScope;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import java.time.*;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StudyFlashcardHeartbeatTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ClassAllocationService allocations = mock(ClassAllocationService.class);
    private final StudyPlanService plans = mock(StudyPlanService.class);
    private final ClassService classes = mock(ClassService.class);
    private final Instant now = Instant.parse("2026-10-30T00:00:00Z");
    private final StudyEvidenceService service = new StudyEvidenceService(mongo, allocations, plans, classes,
            Clock.fixed(now, ZoneOffset.UTC));
    private final ClassAllocation allocation = new ClassAllocation();
    private final StudyPlan plan = new StudyPlan();
    @BeforeEach void setup() {
        allocation.setId("a1"); allocation.setClassId("c1"); allocation.setVersionId("v1");
        when(allocations.access("c1", "a1", "student", true)).thenReturn(allocation);
        when(classes.detail("c1", "student")).thenReturn(new ClassDtos.ClassResponse("c1", "Class", "", "teacher",
                false, 1, null, now, now, List.of()));
        when(plans.resolve(allocation, "v1")).thenReturn(plan);
        activity("FLASHCARD");
    }
    private void activity(String kind) {
        plan.setActivities(List.of(new StudyPlan.Activity("FLASHCARD:cards", kind, "n1", "Cards", null, false, 0, List.of())));
    }
    private StudyEvidenceService.Heartbeat heartbeat() {
        return new StudyEvidenceService.Heartbeat("11111111-1111-4111-8111-111111111111", "FLASHCARD:cards", now, null, false, 1);
    }
    @Test void recordsAllocatedFlashcardActivityWithoutApprovingTheStudyPlan() {
        var result = service.heartbeat("c1", "a1", "v1", heartbeat(), "student");
        assertThat(plan.isConfigured()).isFalse();
        assertThat(result.satisfied()).isFalse();
        assertThat(result.confirmedAt()).isNull();
        var event = ArgumentCaptor.forClass(StudyEvent.class);
        verify(mongo).insert(event.capture());
        assertThat(event.getValue().getScope()).isEqualTo(new LearningScope("c1", "a1", "v1", "FLASHCARD:cards"));
        assertThat(event.getValue().getUserId()).isEqualTo("student");
        verify(mongo, never()).upsert(any(Query.class), any(Update.class), eq(StudyResourceState.class));
        verify(mongo, never()).save(any(StudyPlan.class));
    }
    @ParameterizedTest @ValueSource(strings = {"DOCUMENT", "VIDEO", "QUIZ", "ASSIGNMENT", "UNCLASSIFIED"})
    void retainsThePlanRequirementForOtherActivities(String kind) {
        activity(kind);
        assertThatThrownBy(() -> service.heartbeat("c1", "a1", "v1", heartbeat(), "student"))
                .isInstanceOfSatisfying(AppException.class, error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STUDY_PLAN_REQUIRED));
        verifyNoInteractions(mongo);
    }
    @Test void deniesStalePublicationAndRevokedClassAccessBeforeWriting() {
        assertThatThrownBy(() -> service.heartbeat("c1", "a1", "old-version", heartbeat(), "student"))
                .isInstanceOf(AppException.class);
        when(allocations.access("c1", "a1", "student", true)).thenThrow(new AppException(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.heartbeat("c1", "a1", "v1", heartbeat(), "student"))
                .isInstanceOf(AppException.class);
        verifyNoInteractions(mongo);
    }
}
