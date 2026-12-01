package com.techmap.classes;

import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.dto.response.roadmap.*;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import java.time.Instant;
import java.util.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class ClassSharedRoadmapsTest {
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    final ClassRoadmapAllocationService service = new ClassRoadmapAllocationService(mongo, mock(RoadMapRepository.class), versions);
    final Classroom.Student learner = new Classroom.Student("student", "Student", Instant.now());
    final Classroom first = classroom("class-1", "Class One");
    final Classroom second = classroom("class-2", "Class Two");
    final ClassRoadmapAllocation a = ClassRoadmapAllocation.builder().id("a").classId("class-1").roadmapId("roadmap").build();
    final ClassRoadmapAllocation b = ClassRoadmapAllocation.builder().id("b").classId("class-2").roadmapId("roadmap").build();

    ClassSharedRoadmapsTest() {
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of(first, second));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(a, b));
        var source = RoadMap.builder().ownerId("teacher").name("Secret Draft").build();
        source.setId("roadmap");
        when(mongo.find(any(Query.class), eq(RoadMap.class))).thenReturn(List.of(source));
        when(mongo.find(any(Query.class), eq(NodeProgressTracking.class))).thenReturn(List.of());
        when(versions.getCurrent("roadmap")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap")
                .name("Published Python").nodes(List.of()).edges(List.of()).build());
    }
    Classroom classroom(String id, String name) {
        var value = new Classroom(); value.setId(id); value.setName(name); value.setStudents(List.of(learner)); return value;
    }
    @Test void sameRoadmapInTwoClassesKeepsTwoSeparateAllocationContextsAndOnlyPublishedMetadata() {
        var rows = service.listSharedRoadmaps("student", null, null);
        assertThat(rows).extracting(RoadmapResponse::getAllocationId).containsExactly("a", "b");
        assertThat(rows).extracting(RoadmapResponse::getClassName).containsExactly("Class One", "Class Two");
        assertThat(rows).allSatisfy(row -> { assertThat(row.getName()).isEqualTo("Published Python"); assertThat(row.getPermission().name()).isEqualTo("VIEW"); });
        verify(versions, times(1)).getCurrent("roadmap");
    }
    @Test void allocationOfAClassTeacherWhoDoesNotOwnTheRoadmapStaysListed() {
        first.setOwnerId("co-editor"); second.setOwnerId("teacher");
        assertThat(service.listSharedRoadmaps("student", null, null)).extracting(RoadmapResponse::getAllocationId)
                .containsExactly("a", "b");
    }
    @Test void everyRowDescribesItsOwnSourceWithGroupNameScheduleAndProgress() {
        var start = Instant.parse("2026-12-01T00:00:00Z"); var deadline = Instant.parse("2026-12-15T00:00:00Z");
        a.setGroupId("group"); a.setStartAt(start); a.setDeadlineAt(deadline);
        var group = new ClassGroup(); group.setId("group"); group.setClassId("class-1"); group.setName("Team A");
        group.setMembers(List.of(learner));
        when(mongo.findById("group", ClassGroup.class)).thenReturn(group);
        when(mongo.find(any(Query.class), eq(ClassGroup.class))).thenReturn(List.of(group));
        var rows = service.listSharedRoadmaps("student", null, null);
        assertThat(rows).allSatisfy(row -> assertThat(row.getSources()).hasSize(1));
        var first = rows.getFirst().getSources().getFirst();
        assertThat(first.getKind()).isEqualTo(RoadmapSourceResponse.Kind.CLASS);
        assertThat(first.getAllocationId()).isEqualTo("a");
        assertThat(first.getClassName()).isEqualTo("Class One");
        assertThat(first.getGroupName()).isEqualTo("Team A");
        assertThat(first.getStartAt()).isEqualTo(start);
        assertThat(first.getDeadlineAt()).isEqualTo(deadline);
        assertThat(first.getPublishedAvailable()).isTrue();
        assertThat(first.getProgress()).isNotNull();
        var second = rows.get(1).getSources().getFirst();
        assertThat(second.getGroupName()).isNull();
        assertThat(second.getDeadlineAt()).isNull();
    }
    @Test void doesNotGrantAGroupAllocationToANonMemberOrToAnOldEnrollment() {
        a.setGroupId("group"); var group = new ClassGroup(); group.setId("group"); group.setClassId("class-1");
        group.setMembers(List.of(new Classroom.Student("student", "Old enrollment", learner.joinedAt())));
        when(mongo.findById("group", ClassGroup.class)).thenReturn(group);
        assertThat(service.listSharedRoadmaps("student", null, null)).extracting(RoadmapResponse::getAllocationId).containsExactly("b");
    }
    @Test void rejectsFormerClassMembersEvenWhenTheQueryReturnsAStaleClass() {
        first.setStudents(List.of()); second.setStudents(List.of());
        assertThat(service.listSharedRoadmaps("student", null, null)).isEmpty();
    }
    @Test void searchAndCategoryFiltersDoNotExposeUnpublishedDraftMetadata() {
        assertThat(service.listSharedRoadmaps("student", "Secret Draft", null)).isEmpty();
        assertThat(service.listSharedRoadmaps("student", "Python", null)).hasSize(2);
        assertThat(service.listSharedRoadmaps("student", null, "another-category")).isEmpty();
    }
    @Test void deletedSourcesAreNotListed() {
        when(mongo.find(any(Query.class), eq(RoadMap.class))).thenReturn(List.of());
        assertThat(service.listSharedRoadmaps("student", null, null)).isEmpty();
    }
}
