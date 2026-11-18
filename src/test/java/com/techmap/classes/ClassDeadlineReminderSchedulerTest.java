package com.techmap.classes;

import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.messaging.*;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import java.time.*;
import java.util.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class ClassDeadlineReminderSchedulerTest {
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    final NotificationStreamPublisher publisher = mock(NotificationStreamPublisher.class);
    final ClassDeadlineReminderScheduler scheduler = new ClassDeadlineReminderScheduler(mongo, allocations, versions, publisher);
    final Instant now = Instant.now();
    final Classroom.Student student = new Classroom.Student("student", "Student", now);
    final Classroom classroom = new Classroom();
    final ClassRoadmapAllocation allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class")
            .roadmapId("roadmap").deadlineAt(now.plusSeconds(3600)).build();

    ClassDeadlineReminderSchedulerTest() {
        classroom.setId("class"); classroom.setOwnerId("teacher"); classroom.setStudents(List.of(student));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        when(mongo.findById("allocation", ClassRoadmapAllocation.class)).thenReturn(allocation);
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        when(versions.getCurrent("roadmap")).thenReturn(RoadmapPublishedResponse.builder().nodes(List.of()).edges(List.of()).build());
    }
    ClassDeadlineReminder reminder(String type) {
        return ClassDeadlineReminder.builder().id("stable-event").allocationId("allocation").studentId("student")
                .enrollment(student.enrollmentId()).target("ALLOCATION").deadlineAt(allocation.getDeadlineAt())
                .alertType(type).deliveryStatus("PENDING").build();
    }
    @Test void within24HoursSchedulesOneStableReminderForTheCurrentLearner() {
        scheduler.enqueueAt(now); scheduler.enqueueAt(now);
        var captured = org.mockito.ArgumentCaptor.forClass(ClassDeadlineReminder.class);
        verify(mongo, times(2)).insert(captured.capture());
        assertThat(captured.getAllValues()).extracting(ClassDeadlineReminder::getId).containsOnly(captured.getValue().getId());
        assertThat(captured.getValue().getAlertType()).isEqualTo("DUE_SOON");
        assertThat(captured.getValue().getStudentId()).isEqualTo("student");
    }
    @Test void aDeadlineAtTheBoundaryIsOverdueAndFarFutureDeadlinesAreNotScheduled() {
        allocation.setDeadlineAt(now); scheduler.enqueueAt(now);
        var captured = org.mockito.ArgumentCaptor.forClass(ClassDeadlineReminder.class); verify(mongo).insert(captured.capture());
        assertThat(captured.getValue().getAlertType()).isEqualTo("OVERDUE");
        clearInvocations(mongo); allocation.setDeadlineAt(now.plus(Duration.ofDays(2))); scheduler.enqueueAt(now);
        verify(mongo, never()).insert(any(ClassDeadlineReminder.class));
    }
    @Test void brokerFailureLeavesTheReminderPendingForRetry() {
        when(mongo.find(any(Query.class), eq(ClassDeadlineReminder.class))).thenReturn(List.of(reminder("DUE_SOON")));
        doThrow(new IllegalStateException("broker unavailable")).when(publisher).publish(any());
        scheduler.dispatchPending();
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(ClassDeadlineReminder.class));
    }
    @Test void changedDeadlinesAndRemovedMembershipsDoNotReceiveOldReminders() {
        var pending = reminder("DUE_SOON");
        when(mongo.find(any(Query.class), eq(ClassDeadlineReminder.class))).thenReturn(List.of(pending));
        allocation.setDeadlineAt(now.plusSeconds(7200)); scheduler.dispatchPending();
        verifyNoInteractions(publisher);
        allocation.setDeadlineAt(pending.getDeadlineAt()); classroom.setStudents(List.of()); scheduler.dispatchPending();
        verifyNoInteractions(publisher);
    }
    @Test void validDeliveryUsesTheAuthorizedClassAllocationReferenceAndStableEventId() {
        when(mongo.find(any(Query.class), eq(ClassDeadlineReminder.class))).thenReturn(List.of(reminder("DUE_SOON")));
        scheduler.dispatchPending();
        var message = org.mockito.ArgumentCaptor.forClass(NotificationEventMessage.class); verify(publisher).publish(message.capture());
        assertThat(message.getValue().getReferenceType()).isEqualTo("CLASS_ALLOCATION");
        assertThat(message.getValue().getReferenceId()).contains("allocation", "roadmap", "class");
        assertThat(message.getValue().getMetadata()).containsEntry("eventId", "stable-event");
    }
}
