package com.techmap.classes;

import com.techmap.roadmap.messaging.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClassAllocationNotificationDispatcherTest {
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final NotificationStreamPublisher publisher = mock(NotificationStreamPublisher.class);
    final ClassAllocationNotificationDispatcher dispatcher = new ClassAllocationNotificationDispatcher(mongo, publisher);
    final Classroom.Student first = new Classroom.Student("first", "First", Instant.now());
    final Classroom classroom = new Classroom();
    final ClassGroup group = new ClassGroup();
    final ClassRoadmapAllocation allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap").groupId("group")
            .events(List.of(ClassRoadmapAllocation.ChangeEvent.builder().id("event").type("SCHEDULE_UPDATED").deliveryStatus("PENDING").build())).build();

    ClassAllocationNotificationDispatcherTest() {
        classroom.setId("class"); classroom.setStudents(List.of(first, new Classroom.Student("second", "Second", Instant.now())));
        group.setId("group"); group.setClassId("class"); group.setMembers(List.of(first));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        when(mongo.findById("group", ClassGroup.class)).thenReturn(group);
    }

    @Test void resolvesCurrentGroupRecipientsAndKeepsAStableReferenceAcrossRetries() throws Exception {
        dispatcher.dispatchPending(); dispatcher.dispatchPending();
        var messages = org.mockito.ArgumentCaptor.forClass(NotificationEventMessage.class);
        verify(publisher, times(2)).publish(messages.capture());
        assertThat(messages.getAllValues()).allSatisfy(message -> {
            assertThat(message.getReceiverUserId()).isEqualTo("first");
            assertThat(message.getReferenceType()).isEqualTo("CLASS_ALLOCATION");
            assertThat(message.getMetadata().get("eventId")).isEqualTo("allocation:allocation:event:first");
            assertThat(message.getMetadata().get("changeSummary")).doesNotContain("answer", "Second");
        });
        var reference = new com.fasterxml.jackson.databind.ObjectMapper().readTree(messages.getValue().getReferenceId());
        assertThat(reference.path("classId").asText()).isEqualTo("class");
        assertThat(reference.path("allocationId").asText()).isEqualTo("allocation");
        assertThat(reference.path("roadmapId").asText()).isEqualTo("roadmap");
    }

    @Test void brokerFailureLeavesTheEventPending() {
        doThrow(new IllegalStateException("broker unavailable")).when(publisher).publish(any());
        dispatcher.dispatchPending();
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(ClassRoadmapAllocation.class));
    }

    @Test void scheduleNoticeIncludesTheActualDeadlineAndOnlyCurrentGroupLearners() {
        var deadline = Instant.parse("2026-12-01T10:00:00Z");
        allocation.setDeadlineAt(deadline); allocation.setNodeDeadlines(java.util.Map.of()); allocation.setActivityDeadlines(java.util.Map.of());
        var event = allocation.getEvents().getFirst(); event.setScheduleSnapshot(true); event.setDeadlineChanged(true); event.setDeadlineAt(deadline);
        event.setNodeDeadlines(java.util.Map.of()); event.setActivityDeadlines(java.util.Map.of());
        dispatcher.dispatchPending();
        var message = org.mockito.ArgumentCaptor.forClass(NotificationEventMessage.class);
        verify(publisher).publish(message.capture());
        assertThat(message.getValue().getTemplateKey()).isEqualTo("CLASS_LEARNING_ALERT");
        assertThat(message.getValue().getReceiverUserId()).isEqualTo("first");
        assertThat(message.getValue().getMetadata()).containsEntry("alertType", "DEADLINE_ASSIGNED")
                .containsEntry("deadlineAt", deadline.toString());
    }

    @Test void anOlderScheduleEventDoesNotAnnounceADeadlineThatHasAlreadyChanged() {
        var event = allocation.getEvents().getFirst(); event.setScheduleSnapshot(true);
        event.setDeadlineAt(Instant.parse("2026-12-01T10:00:00Z"));
        allocation.setDeadlineAt(Instant.parse("2026-12-02T10:00:00Z"));
        dispatcher.dispatchPending();
        verifyNoInteractions(publisher);
    }

    @Test void leavingAndRejoiningDoesNotRevivePendingGroupRecipients() {
        classroom.setStudents(List.of(new Classroom.Student(first.userId(), first.displayName(), first.joinedAt())));
        dispatcher.dispatchPending();
        verify(publisher, never()).publish(any());
    }
}
