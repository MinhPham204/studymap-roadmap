package com.techmap.classes;

import com.techmap.learning.entity.Quiz;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.eq;

class ClassActivityPlacementServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    private final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    private final ClassActivityPlacementService service = new ClassActivityPlacementService(mongo, allocations, versions);

    @Test
    void createsClassPlacementOnlyForNodeInCurrentPublishedAndOwnedQuiz() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1")
                        .roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1")
                .nodes(List.of(Node.builder().nodeId("published-node").build())).build());
        when(mongo.findById("quiz-1", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.save(any(ClassActivityPlacement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.place("class-1", "allocation-1", new ClassActivityPlacementRequest(
                RoadmapActivityAttachment.Scope.NODE, "published-node", RoadmapActivityAttachment.AssetType.QUIZ,
                "quiz-1", 2), "teacher-1");

        assertThat(result.getAllocationId()).isEqualTo("allocation-1");
        assertThat(result.getRoadmapId()).isEqualTo("roadmap-1");
        assertThat(result.getNodeId()).isEqualTo("published-node");
        verify(mongo).save(any(ClassActivityPlacement.class));
    }

    @Test
    void rejectsNodeMissingFromPublished() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1")
                        .roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder()
                .roadmapId("roadmap-1").nodes(List.of()).build());

        assertThatThrownBy(() -> service.place("class-1", "allocation-1", new ClassActivityPlacementRequest(
                RoadmapActivityAttachment.Scope.NODE, "draft-only-node", RoadmapActivityAttachment.AssetType.QUIZ,
                "quiz-1", 0), "teacher-1")).isInstanceOf(AppException.class);
        verify(mongo, never()).save(any(ClassActivityPlacement.class));
    }

    @Test
    void learnerReadsOnlyThePlacementListForTheirOwnAllocation() {
        when(allocations.requireLearnerAllocation("allocation-1", "student-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(allocations.requireLearnerAllocation("allocation-2", "student-2"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-2").classId("class-2").roadmapId("roadmap-1").build());
        when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(ClassActivityPlacement.class)))
                .thenReturn(List.of(ClassActivityPlacement.builder().allocationId("allocation-1").assetId("quiz-1").build()))
                .thenReturn(List.of(ClassActivityPlacement.builder().allocationId("allocation-2").assetId("quiz-2").build()));

        var first = service.listForLearner("class-1", "allocation-1", "student-1");
        var second = service.listForLearner("class-2", "allocation-2", "student-2");

        assertThat(first).extracting(ClassActivityPlacement::getAssetId).containsExactly("quiz-1");
        assertThat(second).extracting(ClassActivityPlacement::getAssetId).containsExactly("quiz-2");
    }

    @Test
    void rejectsLearnerWhoIsNotMemberOfAllocationClass() {
        when(allocations.requireLearnerAllocation("allocation-1", "outsider"))
                .thenThrow(new AppException(com.techmap.shared.exception.ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.listForLearner("class-1", "allocation-1", "outsider"))
                .isInstanceOf(AppException.class);
        verify(mongo, never()).find(any(org.springframework.data.mongodb.core.query.Query.class),
                eq(ClassActivityPlacement.class));
    }

    @Test
    void replacesOnlyExpectedPlacementAssetAndWritesEmbeddedOutboxEvent() {
        var allocation = ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build();
        var oldPlacement = ClassActivityPlacement.builder().id("placement-1").logicalActivityId("activity-1")
                .allocationId("allocation-1").roadmapId("roadmap-1").scope(RoadmapActivityAttachment.Scope.ROADMAP)
                .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-old").active(true).build();
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1")).thenReturn(allocation);
        when(mongo.findOne(any(org.springframework.data.mongodb.core.query.Query.class), eq(ClassActivityPlacement.class)))
                .thenReturn(oldPlacement);
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1").build());
        when(mongo.findById("quiz-new", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.findAndModify(any(org.springframework.data.mongodb.core.query.Query.class), any(), any(),
                eq(ClassActivityPlacement.class))).thenAnswer(invocation -> ClassActivityPlacement.builder()
                        .id("placement-1").logicalActivityId("activity-1").allocationId("allocation-1")
                        .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-new")
                        .events(List.of(ClassActivityPlacement.ChangeEvent.builder().requestId("req-1")
                                .eventType("PLACEMENT_ASSET_REPLACED").oldAssetId("quiz-old").newAssetId("quiz-new")
                                .deliveryStatus("PENDING").build())).build());

        var result = service.replaceAsset("class-1", "allocation-1", "placement-1",
                new PatchClassActivityPlacementRequest("req-1", "quiz-old", "quiz-new"), "teacher-1");

        assertThat(result.getAssetId()).isEqualTo("quiz-new");
        assertThat(result.getEvents()).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo("PLACEMENT_ASSET_REPLACED");
            assertThat(event.getDeliveryStatus()).isEqualTo("PENDING");
        });
        verify(mongo).findAndModify(any(org.springframework.data.mongodb.core.query.Query.class),
                any(org.springframework.data.mongodb.core.query.Update.class), any(), eq(ClassActivityPlacement.class));
    }

    @Test
    void rejectsPlacementPatchWhenCompareAndSetLosesRace() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1")).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(mongo.findOne(any(org.springframework.data.mongodb.core.query.Query.class), eq(ClassActivityPlacement.class)))
                .thenReturn(ClassActivityPlacement.builder().id("placement-1").allocationId("allocation-1")
                        .scope(RoadmapActivityAttachment.Scope.ROADMAP).assetType(RoadmapActivityAttachment.AssetType.QUIZ)
                        .assetId("quiz-old").active(true).build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1").build());
        when(mongo.findById("quiz-new", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.findAndModify(any(org.springframework.data.mongodb.core.query.Query.class), any(), any(),
                eq(ClassActivityPlacement.class))).thenReturn(null);

        assertThatThrownBy(() -> service.replaceAsset("class-1", "allocation-1", "placement-1",
                new PatchClassActivityPlacementRequest("req-race", "quiz-old", "quiz-new"), "teacher-1"))
                .isInstanceOf(AppException.class);
    }

    @Test
    void overridesSharedPublishedActivityOnlyForSelectedAllocationAndKeepsLogicalIdentity() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1")).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        var shared = RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                .scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node-1")
                .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-shared").position(3).build();
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1")
                .nodes(List.of(Node.builder().nodeId("node-1").build())).attachments(List.of(shared)).build());
        when(mongo.findById("quiz-copy", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.findOne(any(org.springframework.data.mongodb.core.query.Query.class), eq(ClassActivityPlacement.class)))
                .thenReturn(null);
        when(mongo.insert(any(ClassActivityPlacement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.overridePublishedActivity("class-1", "allocation-1", "activity-1",
                new OverridePublishedActivityRequest("request-1", "quiz-shared", "quiz-copy",
                        RoadmapActivityAttachment.AssetType.QUIZ), "teacher-1");

        assertThat(result.isOverridesSharedActivity()).isTrue();
        assertThat(result.getLogicalActivityId()).isEqualTo("activity-1");
        assertThat(result.getAssetId()).isEqualTo("quiz-copy");
        assertThat(result.getId()).isEqualTo(java.util.UUID.nameUUIDFromBytes(
                "allocation-1\u0000activity-1".getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString());
        assertThat(result.getEvents()).singleElement().satisfies(event -> {
            assertThat(event.getOldAssetId()).isEqualTo("quiz-shared");
            assertThat(event.getNewAssetId()).isEqualTo("quiz-copy");
            assertThat(event.getDeliveryStatus()).isEqualTo("PENDING");
        });
        verify(mongo).insert(any(ClassActivityPlacement.class));
    }
}
