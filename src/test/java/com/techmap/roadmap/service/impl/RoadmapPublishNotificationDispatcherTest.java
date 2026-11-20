package com.techmap.roadmap.service.impl;

import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.Classroom;
import com.techmap.roadmap.entity.RoadmapPublishEvent;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RoadmapPublishNotificationDispatcherTest {
    @Test
    void dispatchesPlacementUpdatesToOnlyTheAllocationStudentsAndMarksOutboxSent() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        NotificationStreamPublisher publisher = mock(NotificationStreamPublisher.class);
        RoadmapPublishNotificationDispatcher dispatcher = new RoadmapPublishNotificationDispatcher(mongo, publisher);
        var event = ClassActivityPlacement.ChangeEvent.builder().requestId("request-1")
                .eventType("PLACEMENT_ASSET_REPLACED").oldAssetId("old").newAssetId("new")
                .actorId("teacher-1").createdAt(java.time.Instant.now()).deliveryStatus("PENDING").build();
        var placement = ClassActivityPlacement.builder().id("placement-1").allocationId("allocation-1")
                .roadmapId("roadmap-1").events(List.of(event)).build();
        var allocation = ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1")
                .roadmapId("roadmap-1").build();
        Classroom classroom = new Classroom(); classroom.setId("class-1");
        classroom.setStudents(List.of(new Classroom.Student("student-1", "Student", java.time.Instant.now())));
        when(mongo.find(any(Query.class), eq(RoadmapPublishEvent.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(List.of(placement));
        when(mongo.findById("allocation-1", ClassRoadmapAllocation.class)).thenReturn(allocation);
        when(mongo.findById("class-1", Classroom.class)).thenReturn(classroom);
        when(mongo.findById("roadmap-1", RoadmapPublishedCurrent.class)).thenReturn(
                RoadmapPublishedCurrent.builder().roadmapId("roadmap-1").name("Map").build());

        dispatcher.dispatchPending();

        verify(publisher).publish(argThat(message -> "student-1".equals(message.getReceiverUserId())
                && message.getMetadata().get("allocationId").equals("allocation-1")
                && message.getMetadata().get("eventId").contains("placement-1")));
        verify(mongo).updateFirst(any(Query.class), any(Update.class), eq(ClassActivityPlacement.class));
    }

    @Test
    void leavesPlacementEventPendingWhenNotificationPublishFailsForRetry() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        NotificationStreamPublisher publisher = mock(NotificationStreamPublisher.class);
        doThrow(new IllegalStateException("broker unavailable")).when(publisher).publish(any());
        RoadmapPublishNotificationDispatcher dispatcher = new RoadmapPublishNotificationDispatcher(mongo, publisher);
        var event = ClassActivityPlacement.ChangeEvent.builder().requestId("request-1")
                .deliveryStatus("PENDING").build();
        var placement = ClassActivityPlacement.builder().id("placement-1").allocationId("allocation-1")
                .roadmapId("roadmap-1").events(List.of(event)).build();
        Classroom classroom = new Classroom(); classroom.setId("class-1");
        classroom.setStudents(List.of(new Classroom.Student("student-1", "Student", java.time.Instant.now())));
        when(mongo.find(any(Query.class), eq(RoadmapPublishEvent.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(List.of(placement));
        when(mongo.findById("allocation-1", ClassRoadmapAllocation.class)).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(mongo.findById("class-1", Classroom.class)).thenReturn(classroom);
        when(mongo.findById("roadmap-1", RoadmapPublishedCurrent.class)).thenReturn(
                RoadmapPublishedCurrent.builder().roadmapId("roadmap-1").build());

        dispatcher.dispatchPending();

        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(ClassActivityPlacement.class));
    }

    @Test
    void sendsCommittedEventOnlyToStudentsInAllocationsCapturedByTheEvent() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        NotificationStreamPublisher publisher = mock(NotificationStreamPublisher.class);
        RoadmapPublishNotificationDispatcher dispatcher = new RoadmapPublishNotificationDispatcher(mongo, publisher);
        RoadmapPublishEvent event = RoadmapPublishEvent.builder().id("outbox-1").roadmapId("roadmap-1")
                .publishedEventId("event-1").actorId("teacher-1").deliveryStatus("PENDING")
                .affectedAllocationIds(List.of("allocation-1"))
                .changes(List.of(RoadmapPublishEvent.Change.builder().type("NODE_UPDATED").logicalId("node-1").build()))
                .build();
        Classroom classroom = new Classroom(); classroom.setId("class-1");
        classroom.setStudents(List.of(new Classroom.Student("student-1", "Student", java.time.Instant.now())));
        when(mongo.find(any(Query.class), eq(RoadmapPublishEvent.class))).thenReturn(List.of(event));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(
                ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build()));
        when(mongo.findById("class-1", Classroom.class)).thenReturn(classroom);
        when(mongo.findById("roadmap-1", RoadmapPublishedCurrent.class)).thenReturn(
                RoadmapPublishedCurrent.builder().roadmapId("roadmap-1").name("Roadmap").build());

        dispatcher.dispatchPending();

        verify(publisher).publish(argThat(message -> "ROADMAP_UPDATED".equals(message.getTemplateKey())
                && "student-1".equals(message.getReceiverUserId())
                && "CLASS_ALLOCATION".equals(message.getReferenceType())
                && message.getReferenceId().contains("\"allocationId\":\"allocation-1\"")
                && message.getMetadata().get("eventId").equals("outbox-1:allocation-1:student-1")
                && message.getMetadata().get("changeSummary").contains("learning topic was updated")));
        verify(mongo).updateFirst(any(Query.class), any(Update.class), eq(RoadmapPublishEvent.class));
        verify(mongo).updateFirst(any(Query.class), any(Update.class), eq(RoadmapPublishedCurrent.class));
    }

    @Test
    void dispatchesRedoNoticeOnlyToTheNamedStudentAndMarksItSent() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        NotificationStreamPublisher publisher = mock(NotificationStreamPublisher.class);
        RoadmapPublishNotificationDispatcher dispatcher = new RoadmapPublishNotificationDispatcher(mongo, publisher);
        stubRedoAudience(mongo);
        var requirement = com.techmap.learning.entity.LearningRedoRequirement.builder().id("redo-1")
                .allocationId("allocation-1").roadmapId("roadmap-1").studentId("student-1")
                .reason("Updated instructions").notificationStatus("PENDING").build();
        when(mongo.find(any(Query.class), eq(RoadmapPublishEvent.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.LearningRedoRequirement.class)))
                .thenReturn(List.of(requirement));
        when(mongo.findById("roadmap-1", RoadmapPublishedCurrent.class)).thenReturn(
                RoadmapPublishedCurrent.builder().roadmapId("roadmap-1").name("Map").build());

        dispatcher.dispatchPending();

        verify(publisher).publish(argThat(message -> "student-1".equals(message.getReceiverUserId())
                && message.getMetadata().get("allocationId").equals("allocation-1")
                && message.getMetadata().get("eventId").equals("redo:redo-1:student-1")));
        verify(mongo).updateFirst(any(Query.class), any(Update.class), eq(com.techmap.learning.entity.LearningRedoRequirement.class));
    }

    @Test
    void keepsRedoNotificationPendingWhenPublisherFails() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        NotificationStreamPublisher publisher = mock(NotificationStreamPublisher.class);
        doThrow(new IllegalStateException("broker unavailable")).when(publisher).publish(any());
        RoadmapPublishNotificationDispatcher dispatcher = new RoadmapPublishNotificationDispatcher(mongo, publisher);
        stubRedoAudience(mongo);
        var requirement = com.techmap.learning.entity.LearningRedoRequirement.builder().id("redo-1")
                .allocationId("allocation-1").roadmapId("roadmap-1").studentId("student-1")
                .notificationStatus("PENDING").build();
        when(mongo.find(any(Query.class), eq(RoadmapPublishEvent.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.LearningRedoRequirement.class)))
                .thenReturn(List.of(requirement));

        dispatcher.dispatchPending();

        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(com.techmap.learning.entity.LearningRedoRequirement.class));
    }

    private void stubRedoAudience(MongoTemplate mongo) {
        when(mongo.findById("allocation-1", ClassRoadmapAllocation.class)).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        Classroom classroom = new Classroom(); classroom.setId("class-1");
        classroom.setStudents(List.of(new Classroom.Student("student-1", "Student", java.time.Instant.now())));
        when(mongo.findById("class-1", Classroom.class)).thenReturn(classroom);
    }
}
