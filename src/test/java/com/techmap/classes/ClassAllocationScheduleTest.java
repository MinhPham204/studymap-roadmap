package com.techmap.classes;

import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import static com.techmap.classes.ClassRoadmapAllocationDtos.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClassAllocationScheduleTest {
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    final ClassRoadmapAllocationService service = new ClassRoadmapAllocationService(mongo, mock(RoadMapRepository.class), versions);
    final ClassRoadmapAllocation allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap").build();
    final Instant start = Instant.parse("2030-01-01T00:00:00Z");
    final Instant deadline = start.plusSeconds(86400);

    ClassAllocationScheduleTest() {
        Classroom classroom = new Classroom(); classroom.setId("class"); classroom.setOwnerId("teacher");
        classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.now())));
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        when(mongo.findById("allocation", ClassRoadmapAllocation.class)).thenReturn(allocation);
        when(versions.getCurrent("roadmap")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap")
                .nodes(List.of(Node.builder().nodeId("node").build())).build());
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(ClassRoadmapAllocation.class))).thenReturn(allocation);
    }

    @Test void storesAllocationScheduleAndNodeOverrideOnlyInTheTargetClass() {
        service.setSchedule("class", "allocation", new ScheduleRequest(start, deadline, Map.of("node", deadline.plusSeconds(3600))), "teacher");
        var query = org.mockito.ArgumentCaptor.forClass(Query.class);
        var update = org.mockito.ArgumentCaptor.forClass(Update.class);
        verify(mongo).findAndModify(query.capture(), update.capture(), any(FindAndModifyOptions.class), eq(ClassRoadmapAllocation.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("_id", "allocation").containsEntry("classId", "class");
        assertThat(update.getValue().getUpdateObject().get("$set", org.bson.Document.class))
                .containsEntry("startAt", start).containsEntry("deadlineAt", deadline)
                .containsEntry("nodeDeadlines", Map.of("node", deadline.plusSeconds(3600)));
    }

    @Test void rejectsInvalidWindowsAndDraftOnlyNodesBeforeAnyWrite() {
        assertThatThrownBy(() -> service.setSchedule("class", "allocation", new ScheduleRequest(start, start.minusSeconds(1), null), "teacher")).isInstanceOf(AppException.class);
        assertThatThrownBy(() -> service.setSchedule("class", "allocation", new ScheduleRequest(start, deadline, Map.of("node", start.minusSeconds(1))), "teacher")).isInstanceOf(AppException.class);
        assertThatThrownBy(() -> service.setSchedule("class", "allocation", new ScheduleRequest(start, deadline, Map.of("draft-node", deadline)), "teacher")).isInstanceOf(AppException.class);
        verify(mongo, never()).findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(ClassRoadmapAllocation.class));
    }

    @Test void removingOverridesRestoresAllocationDeadlineAndRemovingAllDatesLeavesNoDeadline() {
        allocation.setStartAt(start); allocation.setDeadlineAt(deadline); allocation.setNodeDeadlines(Map.of("node", deadline.plusSeconds(1)));
        assertThat(service.effectiveSchedule(allocation, "node").deadlineAt()).isEqualTo(deadline.plusSeconds(1));
        allocation.setNodeDeadlines(Map.of());
        assertThat(service.effectiveSchedule(allocation, "node").deadlineAt()).isEqualTo(deadline);
        allocation.setDeadlineAt(null);
        assertThat(service.effectiveSchedule(allocation, "node").deadlineAt()).isNull();
        service.setSchedule("class", "allocation", new ScheduleRequest(null, null, Map.of()), "teacher");
        verify(mongo).findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(ClassRoadmapAllocation.class));
    }

    @Test void anotherTeacherOrSubstitutedClassCannotEditSchedule() {
        assertThatThrownBy(() -> service.setSchedule("class", "allocation", new ScheduleRequest(start, deadline, null), "outsider")).isInstanceOf(AppException.class);
        assertThatThrownBy(() -> service.setSchedule("other-class", "allocation", new ScheduleRequest(start, deadline, null), "teacher")).isInstanceOf(AppException.class);
        verify(mongo, never()).findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(ClassRoadmapAllocation.class));
    }

    @Test void learnerContentIsBlockedBeforeStartAndStillAvailableAfterDeadline() {
        allocation.setStartAt(start);
        assertThatThrownBy(() -> service.requireLearnerAllocation("allocation", "student")).isInstanceOf(AppException.class);
        allocation.setStartAt(Instant.parse("2020-01-01T00:00:00Z")); allocation.setDeadlineAt(Instant.parse("2020-01-02T00:00:00Z"));
        assertThat(service.requireLearnerAllocation("allocation", "student")).isSameAs(allocation);
    }

    @Test void eachPositionOverridesItsNodeAndAllocationDeadlineIndependently() {
        allocation.setDeadlineAt(deadline);
        allocation.setNodeDeadlines(Map.of("node", deadline.plusSeconds(60)));
        allocation.setActivityDeadlines(Map.of("position-one", deadline.plusSeconds(120), "position-two", deadline.plusSeconds(180)));
        assertThat(service.effectiveSchedule(allocation, "node", "position-one").deadlineAt()).isEqualTo(deadline.plusSeconds(120));
        assertThat(service.effectiveSchedule(allocation, "node", "position-two").deadlineAt()).isEqualTo(deadline.plusSeconds(180));
        allocation.setActivityDeadlines(Map.of());
        assertThat(service.effectiveSchedule(allocation, "node", "position-one").deadlineAt()).isEqualTo(deadline.plusSeconds(60));
    }

    @Test void genericItemDeadlineUsesExplicitThenNodeThenAllocation() {
        allocation.setDeadlineAt(deadline);
        allocation.setNodeDeadlines(Map.of("node", deadline.plusSeconds(60)));
        assertThat(service.effectiveItemSchedule(allocation, "node", deadline.plusSeconds(120)).deadlineAt()).isEqualTo(deadline.plusSeconds(120));
        assertThat(service.effectiveItemSchedule(allocation, "node", null).deadlineAt()).isEqualTo(deadline.plusSeconds(60));
        assertThat(service.effectiveItemSchedule(allocation, null, null).deadlineAt()).isEqualTo(deadline);
        allocation.setDeadlineAt(null);
        assertThat(service.effectiveItemSchedule(allocation, null, null).deadlineAt()).isNull();
    }

    @Test void savesEditsAndRemovesPositionDeadlinesWithoutDuplicatingNoOpEvents() {
        when(versions.getCurrent("roadmap")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap")
                .nodes(List.of(Node.builder().nodeId("node").build()))
                .attachments(List.of(com.techmap.roadmap.entity.RoadmapActivityAttachment.builder().logicalActivityId("one").build(),
                        com.techmap.roadmap.entity.RoadmapActivityAttachment.builder().logicalActivityId("two").build())).build());
        service.setSchedule("class", "allocation", new ScheduleRequest(start, deadline, Map.of(), Map.of("one", deadline, "two", deadline.plusSeconds(60))), "teacher");
        allocation.setStartAt(start); allocation.setDeadlineAt(deadline); allocation.setNodeDeadlines(Map.of());
        allocation.setActivityDeadlines(Map.of("one", deadline, "two", deadline.plusSeconds(60)));
        service.setSchedule("class", "allocation", new ScheduleRequest(start, deadline, Map.of(), allocation.getActivityDeadlines()), "teacher");
        verify(mongo, times(1)).findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(ClassRoadmapAllocation.class));
        service.setSchedule("class", "allocation", new ScheduleRequest(start, deadline, Map.of(), Map.of("two", deadline.plusSeconds(120))), "teacher");
        var updates = org.mockito.ArgumentCaptor.forClass(Update.class);
        verify(mongo, times(2)).findAndModify(any(Query.class), updates.capture(), any(FindAndModifyOptions.class), eq(ClassRoadmapAllocation.class));
        assertThat(updates.getValue().getUpdateObject().get("$set", org.bson.Document.class))
                .containsEntry("activityDeadlines", Map.of("two", deadline.plusSeconds(120)));
        assertThat(updates.getValue().getUpdateObject()).containsKey("$push");
        assertThatThrownBy(() -> service.setSchedule("class", "allocation", new ScheduleRequest(start, deadline, Map.of(), Map.of("foreign-position", deadline)), "teacher")).isInstanceOf(AppException.class);
        assertThatThrownBy(() -> service.setSchedule("class", "allocation", new ScheduleRequest(start, deadline, Map.of(), Map.of("one", start.minusSeconds(1))), "teacher")).isInstanceOf(AppException.class);
    }
}
