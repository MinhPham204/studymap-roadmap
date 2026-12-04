package com.techmap.classes;

import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.entity.ResourceStudyState;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.enums.ENodeType;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.roadmap.service.impl.ResourceStudyService;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClassLearningProgressServiceTest {
    @Mock MongoTemplate mongo;
    @Mock RoadmapVersionService versions;
    @Mock ClassRoadmapAllocationService allocations;
    ClassLearningProgressService service;
    Classroom classroom;
    ClassRoadmapAllocation allocation;

    @BeforeEach void setup() {
        service = new ClassLearningProgressService(mongo, versions, allocations);
        classroom = new Classroom();
        classroom.setId("c1");
        classroom.setOwnerId("teacher");
        classroom.setStudents(List.of(new Classroom.Student("s1", "Learner One", Instant.EPOCH, "enrollment-1")));
        allocation = ClassRoadmapAllocation.builder().id("a1").classId("c1").roadmapId("r1")
                .roadmapVersionId("v1").build();
    }

    @Test void deniesNonOwnerBeforeReadingProgress() {
        when(mongo.findById("c1", Classroom.class)).thenReturn(classroom);

        assertThatThrownBy(() -> service.get("c1", null, null, "ALL", null, 0, 25, "other"))
                .isInstanceOf(AppException.class);
        verifyNoInteractions(versions, allocations);
    }

    @Test void returnsNoDataWhenClassHasNoEligibleAllocationPairs() {
        when(mongo.findById("c1", Classroom.class)).thenReturn(classroom);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of());

        var result = service.get("c1", null, null, "ALL", null, 0, 25, "teacher");

        assertThat(result.classProgress().completed()).isZero();
        assertThat(result.classProgress().total()).isZero();
        assertThat(result.classProgress().status()).isEqualTo("NO_DATA");
        assertThat(result.allocations()).isEmpty();
        verifyNoInteractions(versions, allocations);
    }

    @Test void excludesAllocationsThatHaveNotStartedFromProgressOverview() {
        Node node = Node.builder().nodeId("n1").nodeType(ENodeType.TOPIC_NODE).build();
        ClassRoadmapAllocation future = ClassRoadmapAllocation.builder().id("future").classId("c1")
                .roadmapId("future-roadmap").roadmapVersionId("future-v1")
                .startAt(Instant.now().plusSeconds(3600)).build();
        when(mongo.findById("c1", Classroom.class)).thenReturn(classroom);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation, future));
        when(versions.getCurrent("r1")).thenReturn(RoadmapPublishedResponse.builder().name("Plan").nodes(List.of(node)).build());
        when(mongo.find(any(Query.class), eq(ClassResourcePlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(NodeProgressTracking.class))).thenReturn(List.of());
        when(allocations.effectiveSchedule(any(ClassRoadmapAllocation.class), any()))
                .thenReturn(new ClassRoadmapAllocationDtos.EffectiveSchedule(null, null));

        var result = service.get("c1", null, null, "ALL", null, 0, 25, "teacher");

        assertThat(result.allocations()).extracting(ClassLearningProgressDtos.AllocationSummary::allocationId)
                .containsExactly("a1");
        assertThat(result.classProgress().total()).isEqualTo(1);
        verify(versions, org.mockito.Mockito.never()).getCurrent("future-roadmap");
    }

    @Test void returnsTopicMatrixAndKeepsPartialLearningSeparateFromCompletion() {
        Node inProgress = Node.builder().nodeId("n1").label("First").nodeType(ENodeType.TOPIC_NODE).build();
        Node decorative = Node.builder().nodeId("decorative").label("Decorative").nodeType(ENodeType.NO_TOPIC_NODE).build();
        when(mongo.findById("c1", Classroom.class)).thenReturn(classroom);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        when(versions.getCurrent("r1")).thenReturn(RoadmapPublishedResponse.builder().name("Plan")
                .nodes(List.of(inProgress, decorative, Node.builder().nodeId("n2").label("Second").nodeType(ENodeType.TOPIC_NODE).build())).build());
        NodeProgressTracking tracking = NodeProgressTracking.builder().allocationId("a1").roadmapVersionId("v1")
                .roadmapId("r1").userId("s1").nodeId("n1").trackingStatus(ENodeStatus.IN_PROGRESS).build();
        when(mongo.find(any(Query.class), eq(NodeProgressTracking.class))).thenReturn(List.of(tracking));
        when(mongo.find(any(Query.class), eq(ClassResourcePlacement.class))).thenReturn(List.of());
        when(allocations.effectiveSchedule(eq(allocation), eq("n1")))
                .thenReturn(new ClassRoadmapAllocationDtos.EffectiveSchedule(null, Instant.now().minusSeconds(60)));
        when(allocations.effectiveSchedule(eq(allocation), eq("n2")))
                .thenReturn(new ClassRoadmapAllocationDtos.EffectiveSchedule(null, null));

        var result = service.get("c1", "a1", null, "ALL", null, 0, 25, "teacher");

        assertThat(result.classProgress().completed()).isZero();
        assertThat(result.classProgress().total()).isEqualTo(2);
        assertThat(result.allocation().nodes()).extracting(ClassLearningProgressDtos.NodeSummary::nodeId)
                .containsExactly("n1", "n2");
        assertThat(result.allocation().students()).singleElement().satisfies(student -> {
            assertThat(student.learningStatus()).isEqualTo("IN_PROGRESS");
            assertThat(student.progressPercent()).isZero();
            assertThat(student.cells()).extracting(ClassLearningProgressDtos.MatrixCell::learningStatus)
                    .containsExactly("IN_PROGRESS", "NOT_STARTED");
            assertThat(student.cells().getFirst().deadlineStatus()).isEqualTo("OVERDUE");
        });
        assertThat(result.allocation().nodes().getFirst().inProgress()).isEqualTo(1);
        org.mockito.Mockito.verify(mongo, org.mockito.Mockito.times(1))
                .find(any(Query.class), eq(NodeProgressTracking.class));
        assertThat(result.allocation().students().getFirst().lastLearningActivityAt()).isNull();
    }

    @Test void lastActivityUsesCurrentAllocationVersionAndEffectiveResourceRevision() {
        ResourceNode resource = ResourceNode.builder().resourceId("video-1").fileId("file-current")
                .kind("VIDEO").title("Lesson video").required(true).order(0).build();
        Node node = Node.builder().nodeId("n1").label("First").nodeType(ENodeType.TOPIC_NODE)
                .content("<p>Lesson</p>").resources(List.of(resource)).build();
        ClassRoadmapAllocation otherAllocation = ClassRoadmapAllocation.builder().id("a2").classId("c1")
                .roadmapId("r1").roadmapVersionId("v2").build();
        var activity = new ClassRoadmapAllocationDtos.AllocationActivity("quiz-logical", null, "n1",
                com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ, "quiz-1", "Quiz", true, null, null);
        when(mongo.findById("c1", Classroom.class)).thenReturn(classroom);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation, otherAllocation));
        when(versions.getCurrent("r1")).thenReturn(RoadmapPublishedResponse.builder().name("Plan")
                .nodes(List.of(node)).build());
        when(allocations.learningInventory(allocation)).thenReturn(List.of(activity));
        when(allocations.learningInventory(otherAllocation)).thenReturn(List.of(activity));
        when(allocations.resourceRevision(resource)).thenReturn(
                ResourceStudyService.contentRevisionFor("video-1", "VIDEO", "file-current"));
        when(mongo.find(any(Query.class), eq(ClassResourcePlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(NodeProgressTracking.class))).thenReturn(List.of());
        when(allocations.effectiveSchedule(any(ClassRoadmapAllocation.class), any()))
                .thenReturn(new ClassRoadmapAllocationDtos.EffectiveSchedule(null, null));

        ResourceStudyState current = new ResourceStudyState();
        current.setAllocationId("a1"); current.setRoadmapId("r1"); current.setUserId("s1");
        current.setNodeId("n1"); current.setResourceId("video-1");
        current.setContentRevision(ResourceStudyService.contentRevisionFor("video-1", "VIDEO", "file-current"));
        current.setOpenedAt(Instant.parse("2026-05-01T00:00:00Z"));
        current.setLastPositionAt(Instant.parse("2026-06-03T00:00:00Z"));
        current.setCompletedAt(Instant.parse("2026-06-02T00:00:00Z"));
        ResourceStudyState oldRevision = new ResourceStudyState();
        oldRevision.setAllocationId("a1"); oldRevision.setRoadmapId("r1"); oldRevision.setUserId("s1");
        oldRevision.setNodeId("n1"); oldRevision.setResourceId("video-1");
        oldRevision.setContentRevision("old-revision"); oldRevision.setLastPositionAt(Instant.parse("2026-07-01T00:00:00Z"));
        ResourceStudyState personal = new ResourceStudyState();
        personal.setAllocationId(null); personal.setRoadmapId("r1"); personal.setUserId("s1");
        personal.setNodeId("n1"); personal.setResourceId("video-1"); personal.setContentRevision(current.getContentRevision());
        personal.setLastPositionAt(Instant.parse("2026-08-01T00:00:00Z"));
        when(mongo.find(any(Query.class), eq(ResourceStudyState.class))).thenReturn(List.of(current, oldRevision, personal));

        QuizAttempt latestQuiz = QuizAttempt.builder().allocationId("a1").roadmapId("r1").roadmapVersionId("v1")
                .studentId("s1").logicalActivityId("quiz-logical").assetId("quiz-1")
                .startedAt(LocalDateTime.parse("2026-06-04T00:00:00")).build();
        QuizAttempt staleVersion = QuizAttempt.builder().allocationId("a1").roadmapId("r1").roadmapVersionId("old-v")
                .studentId("s1").logicalActivityId("quiz-logical").assetId("quiz-1")
                .startedAt(LocalDateTime.parse("2026-09-01T00:00:00")).build();
        QuizAttempt otherAllocationEvidence = QuizAttempt.builder().allocationId("a2").roadmapId("r1").roadmapVersionId("v2")
                .studentId("s1").logicalActivityId("quiz-logical").assetId("quiz-1")
                .startedAt(LocalDateTime.parse("2026-10-01T00:00:00")).build();
        when(mongo.find(any(Query.class), eq(QuizAttempt.class))).thenReturn(List.of(latestQuiz, staleVersion, otherAllocationEvidence));

        var result = service.get("c1", "a1", null, "ALL", null, 0, 25, "teacher");

        assertThat(result.allocation().students()).singleElement().satisfies(student ->
                assertThat(student.lastLearningActivityAt()).isEqualTo(Instant.parse("2026-06-04T00:00:00Z")));
    }

    @Test void matrixMaterializesOnlyCurrentPageAndKeepsWholeAudienceAggregates() {
        List<Classroom.Student> students = java.util.stream.IntStream.range(0, 30)
                .mapToObj(index -> new Classroom.Student("s" + index, "Learner " + index, Instant.EPOCH, "enrollment-" + index))
                .toList();
        classroom.setStudents(students);
        List<Node> nodes = java.util.stream.IntStream.range(0, 20)
                .mapToObj(index -> Node.builder().nodeId("n" + index).label("Topic " + index)
                        .nodeType(ENodeType.TOPIC_NODE).build()).toList();
        when(mongo.findById("c1", Classroom.class)).thenReturn(classroom);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        when(versions.getCurrent("r1")).thenReturn(RoadmapPublishedResponse.builder().name("Plan").nodes(nodes).build());
        when(mongo.find(any(Query.class), eq(ClassResourcePlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(NodeProgressTracking.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(ResourceStudyState.class))).thenReturn(List.of());
        when(allocations.effectiveSchedule(any(ClassRoadmapAllocation.class), any()))
                .thenReturn(new ClassRoadmapAllocationDtos.EffectiveSchedule(null, null));

        var result = service.get("c1", "a1", null, "ALL", null, 1, 25, "teacher");

        assertThat(result.totalStudents()).isEqualTo(30);
        assertThat(result.allocation().progress().completed()).isZero();
        assertThat(result.allocation().progress().total()).isEqualTo(600);
        assertThat(result.allocation().nodes()).hasSize(20);
        assertThat(result.allocation().nodes()).allSatisfy(node -> {
            assertThat(node.eligible()).isEqualTo(30);
            assertThat(node.notStarted()).isEqualTo(30);
        });
        assertThat(result.allocation().students()).hasSize(5);
        assertThat(result.allocation().students()).allSatisfy(student -> assertThat(student.cells()).hasSize(20));
        assertThat(result.allocation().students().stream().mapToInt(student -> student.cells().size()).sum()).isEqualTo(100);
        verify(mongo, times(1)).find(any(Query.class), eq(ClassRoadmapAllocation.class));
        verify(mongo, times(1)).find(any(Query.class), eq(ClassResourcePlacement.class));
        verify(mongo, times(1)).find(any(Query.class), eq(NodeProgressTracking.class));
        verify(mongo, times(1)).find(any(Query.class), eq(ResourceStudyState.class));
    }

    @Test void lastActivityQueryFailureIsNotReturnedAsNoActivity() {
        Node node = Node.builder().nodeId("n1").label("First").nodeType(ENodeType.TOPIC_NODE).build();
        when(mongo.findById("c1", Classroom.class)).thenReturn(classroom);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        when(versions.getCurrent("r1")).thenReturn(RoadmapPublishedResponse.builder().name("Plan").nodes(List.of(node)).build());
        when(mongo.find(any(Query.class), eq(ClassResourcePlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(NodeProgressTracking.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(ResourceStudyState.class))).thenThrow(new IllegalStateException("read failed"));
        when(allocations.effectiveSchedule(any(ClassRoadmapAllocation.class), any()))
                .thenReturn(new ClassRoadmapAllocationDtos.EffectiveSchedule(null, null));
        assertThatThrownBy(() -> service.get("c1", "a1", null, "ALL", null, 0, 25, "teacher"))
                .isInstanceOf(IllegalStateException.class).hasMessage("read failed");
    }
}
