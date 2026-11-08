package com.techmap.classes;

import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ClassRoadmapAllocationServiceTest {
    @Test
    void sharedRoadmapsKeepEachAllocationAndUsePublishedMetadataOnly() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        var classroom = classroom();
        classroom.setName("Algorithms class");
        classroom.setStudents(List.of(new Classroom.Student("learner", "Learner", Instant.now())));
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of(classroom));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(
                ClassRoadmapAllocation.builder().id("allocation-1").classId("class").roadmapId("roadmap").build(),
                ClassRoadmapAllocation.builder().id("allocation-2").classId("class").roadmapId("roadmap").build(),
                ClassRoadmapAllocation.builder().id("unpublished").classId("class").roadmapId("draft-only").build()));
        var source = RoadMap.builder().name("Private draft name").ownerId("teacher").build();
        source.setId("roadmap");
        when(mongo.find(any(Query.class), eq(RoadMap.class))).thenReturn(List.of(source));
        var versions = mock(RoadmapVersionService.class);
        when(versions.getCurrentSummaries(List.of("roadmap"))).thenReturn(java.util.Map.of("roadmap",
                com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                        .roadmapId("roadmap").name("Published Algorithms").build()));
        var service = new ClassRoadmapAllocationService(mongo, mock(RoadMapRepository.class), versions);

        var rows = service.listSharedRoadmaps("learner", "Algorithms");

        assertThat(rows).extracting(com.techmap.roadmap.dto.response.roadmap.RoadmapResponse::getAllocationId)
                .containsExactly("allocation-1", "allocation-2");
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.getName()).isEqualTo("Published Algorithms");
            assertThat(row.getClassId()).isEqualTo("class");
            assertThat(row.getClassName()).isEqualTo("Algorithms class");
            assertThat(row.getNodes()).isEmpty();
        });
        var query = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(Classroom.class));
        assertThat(query.getValue().getQueryObject().get("students.userId")).isEqualTo("learner");
        verify(mongo).find(query.capture(), eq(RoadMap.class));
        assertThat(query.getValue().getQueryObject().get("is_deleted")).isEqualTo(false);
        verify(versions).getCurrentSummaries(List.of("roadmap"));
        assertThat(service.listSharedRoadmaps("learner", "Private draft")).isEmpty();
        assertThat(service.listSharedRoadmaps("learner", ".*")).isEmpty();
        when(versions.getCurrentSummaries(List.of("roadmap"))).thenReturn(java.util.Map.of());
        assertThat(service.listSharedRoadmaps("learner", null)).hasSize(2).allSatisfy(row -> {
            assertThat(row.getPublishedAvailable()).isFalse();
            assertThat(row.getName()).isEqualTo("Assigned roadmap");
            assertThat(row.getDescription()).doesNotContain("Private draft");
        });
    }

    @Test
    void sharedRoadmapsDisappearWhenLearnerHasNoCurrentMembership() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of());
        var service = new ClassRoadmapAllocationService(mongo, mock(RoadMapRepository.class), mock(RoadmapVersionService.class));
        assertThat(service.listSharedRoadmaps("removed-learner", null)).isEmpty();
        verify(mongo, never()).find(any(Query.class), eq(ClassRoadmapAllocation.class));
    }
    @Test
    void createStoresRoadmapScopedAllocationsWithoutPinningVersion() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        RoadMapRepository roadmaps = mock(RoadMapRepository.class);
        RoadmapVersionService versions = mock(RoadmapVersionService.class);
        Classroom classroom = classroom();
        RoadMap roadmap = RoadMap.builder().ownerId("teacher").permissions(List.of()).build();
        roadmap.setId("roadmap");
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        when(roadmaps.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(roadmap));
        when(versions.getCurrent("roadmap")).thenReturn(com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder().roadmapId("roadmap").build());
        when(mongo.insert(any(ClassRoadmapAllocation.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ClassRoadmapAllocationService service = new ClassRoadmapAllocationService(mongo, roadmaps, versions);
        var first = service.create("class", "roadmap", "teacher");
        var second = service.create("class", "roadmap", "teacher");

        assertThat(first.allocationId()).isNotEqualTo(second.allocationId());
        var captor = org.mockito.ArgumentCaptor.forClass(ClassRoadmapAllocation.class);
        verify(mongo, times(2)).insert(captor.capture());
        assertThat(captor.getAllValues()).allSatisfy(allocation -> {
            assertThat(allocation.getRoadmapVersionId()).isNull();
            assertThat(allocation.getVersionHistory()).isEmpty();
        });
        verify(versions, never()).getLatest("roadmap");
    }

    @Test
    void classViewResolvesCurrentPublishedRoadmapEvenWhenAllocationHasLegacyVersionPin() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        RoadMapRepository roadmaps = mock(RoadMapRepository.class);
        RoadmapVersionService versions = mock(RoadmapVersionService.class);
        Classroom classroom = classroom();
        classroom.setStudents(List.of(new Classroom.Student("learner", "Learner", Instant.now())));
        ClassRoadmapAllocation allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class")
                .roadmapId("roadmap").roadmapVersionId("legacy-v1").build();
        var current = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").publishEventId("publish-event-2").name("Current").build();
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        when(mongo.findOne(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(allocation);
        when(versions.getCurrent("roadmap")).thenReturn(current);

        ClassRoadmapAllocationService service = new ClassRoadmapAllocationService(mongo, roadmaps, versions);
        var response = service.getPublished("class", "allocation", "learner");

        assertThat(response.published()).isSameAs(current);
        assertThat(response.allocation().roadmapVersionId()).isEqualTo("legacy-v1");
        verify(versions).getCurrent("roadmap");
        verify(versions, never()).getVersion("roadmap", "legacy-v1");
    }

    @Test
    void twoClassAllocationsResolveTheSameCurrentPublishedRoadmapAndOutsiderIsDenied() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        RoadMapRepository roadmaps = mock(RoadMapRepository.class);
        RoadmapVersionService versions = mock(RoadmapVersionService.class);
        Classroom classOne = classroom();
        classOne.setId("class-1");
        classOne.setStudents(List.of(new Classroom.Student("learner-1", "Learner 1", Instant.now())));
        Classroom classTwo = classroom();
        classTwo.setId("class-2");
        classTwo.setStudents(List.of(new Classroom.Student("learner-2", "Learner 2", Instant.now())));
        ClassRoadmapAllocation allocationOne = ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap").build();
        ClassRoadmapAllocation allocationTwo = ClassRoadmapAllocation.builder().id("allocation-2").classId("class-2").roadmapId("roadmap").build();
        var current = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").publishEventId("publish-event-current").name("Current after publish").build();
        when(mongo.findById("class-1", Classroom.class)).thenReturn(classOne);
        when(mongo.findById("class-2", Classroom.class)).thenReturn(classTwo);
        when(mongo.findOne(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(allocationOne, allocationTwo, allocationTwo);
        when(versions.getCurrent("roadmap")).thenReturn(current, current);
        ClassRoadmapAllocationService service = new ClassRoadmapAllocationService(mongo, roadmaps, versions);

        assertThat(service.getPublished("class-1", "allocation-1", "learner-1").published()).isSameAs(current);
        assertThat(service.getPublished("class-2", "allocation-2", "learner-2").published()).isSameAs(current);
        assertThatThrownBy(() -> service.getPublished("class-2", "allocation-2", "outsider"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verify(versions, times(2)).getCurrent("roadmap");
    }

    private static Classroom classroom() {
        Classroom classroom = new Classroom();
        classroom.setId("class"); classroom.setOwnerId("teacher"); classroom.setStudents(List.of());
        return classroom;
    }

}
