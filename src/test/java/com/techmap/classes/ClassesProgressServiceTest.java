package com.techmap.classes;

import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.enums.*;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ClassesProgressServiceTest {
    @Test void countsEligibleLearningTopicsPerAllocationAndLearnerWithNoCrossClassCarryOver() {
        var mongo = mock(MongoTemplate.class);
        var versions = mock(RoadmapVersionService.class);
        var service = new ClassesProgressService(mongo, versions);
        var a = classroom("a");
        var b = classroom("b");
        var aa = ClassRoadmapAllocation.builder().id("aa").classId("a").roadmapId("roadmap").build();
        var ab = ClassRoadmapAllocation.builder().id("ab").classId("b").roadmapId("roadmap").build();
        when(mongo.find(any(Query.class),eq(Classroom.class))).thenReturn(List.of(a,b));
        when(mongo.find(any(Query.class),eq(ClassRoadmapAllocation.class))).thenReturn(List.of(aa,ab));
        when(versions.getCurrent("roadmap")).thenReturn(published("one","two"));
        var completed = NodeProgressTracking.builder().allocationId("aa").roadmapId("roadmap")
                .nodeId("one").userId("student").trackingStatus(ENodeStatus.DONE).build();
        var old = NodeProgressTracking.builder().allocationId("aa").roadmapId("roadmap")
                .nodeId("two").userId("student").roadmapVersionId("old").trackingStatus(ENodeStatus.DONE).build();
        when(mongo.find(any(Query.class),eq(NodeProgressTracking.class))).thenReturn(List.of(completed,completed,old));

        var personal = service.overview("student");
        assertThat(personal.get("a").scope()).isEqualTo("PERSONAL");
        assertThat(personal.get("a").completed()).isEqualTo(1);
        assertThat(personal.get("a").total()).isEqualTo(2);
        assertThat(personal.get("b").completed()).isZero();
        var wholeClass = service.overview("teacher");
        assertThat(wholeClass.get("a").scope()).isEqualTo("CLASS");
        assertThat(wholeClass.get("a").total()).isEqualTo(4);

        when(versions.getCurrent("roadmap")).thenReturn(published("two"));
        assertThat(service.overview("student").get("a").completed()).isZero();
        assertThat(service.overview("student").get("a").total()).isEqualTo(1);
        when(versions.getCurrent("roadmap")).thenReturn(published());
        assertThat(service.overview("student")).isEmpty();
        a.setStudents(List.of());
        b.setStudents(List.of());
        assertThat(service.overview("student")).isEmpty();
    }

    @Test void combinesAllocationsAndHidesTheMetricWhenPublishedIsUnavailable() {
        var mongo = mock(MongoTemplate.class);
        var versions = mock(RoadmapVersionService.class);
        var service = new ClassesProgressService(mongo, versions);
        var classroom = classroom("class");
        var first = ClassRoadmapAllocation.builder().id("first").classId("class").roadmapId("r1").build();
        var second = ClassRoadmapAllocation.builder().id("second").classId("class").roadmapId("r2").build();
        var future = ClassRoadmapAllocation.builder().id("future").classId("class").roadmapId("hidden")
                .startAt(Instant.now().plusSeconds(3600)).build();
        when(mongo.find(any(Query.class),eq(Classroom.class))).thenReturn(List.of(classroom));
        when(mongo.find(any(Query.class),eq(ClassRoadmapAllocation.class))).thenReturn(List.of(first,second,future));
        when(versions.getCurrent("r1")).thenReturn(published("one"));
        when(versions.getCurrent("r2")).thenReturn(published("one","two"));
        assertThat(service.overview("student").get("class").total()).isEqualTo(3);
        assertThat(service.overview("teacher").get("class").total()).isEqualTo(6);
        verify(versions,never()).getCurrent("hidden");
        when(versions.getCurrent("r2")).thenThrow(new com.techmap.shared.exception.AppException(
                com.techmap.shared.exception.ErrorCode.ROADMAP_VERSION_NOT_FOUND));
        assertThat(service.overview("student").get("class").status()).isEqualTo("UNAVAILABLE");
    }

    private RoadmapPublishedResponse published(String... ids) {
        var nodes = new java.util.ArrayList<Node>();
        for(String id : ids) nodes.add(Node.builder().nodeId(id).nodeType(ENodeType.TOPIC_NODE).build());
        nodes.add(Node.builder().nodeId("decoration").nodeType(ENodeType.NO_TOPIC_NODE).build());
        return RoadmapPublishedResponse.builder().nodes(nodes).build();
    }

    private Classroom classroom(String id) {
        var c = new Classroom();
        c.setId(id); c.setOwnerId("teacher");
        c.setStudents(List.of(new Classroom.Student("student","Student",Instant.EPOCH),
                new Classroom.Student("other","Other",Instant.EPOCH)));
        return c;
    }
}
