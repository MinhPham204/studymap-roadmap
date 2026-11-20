package com.techmap.classes;

import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.FlashcardSet;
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
    void unpublishedManualAssetCannotBeSelectedForLearners() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1")).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1").build());
        when(mongo.findById("draft", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").visible(false).build());
        assertThatThrownBy(() -> service.place("class-1", "allocation-1", new ClassActivityPlacementRequest("request",
                RoadmapActivityAttachment.Scope.ROADMAP, null, RoadmapActivityAttachment.AssetType.QUIZ, "draft", 0), "teacher-1"))
                .isInstanceOf(AppException.class);
        verify(mongo, never()).insert(any(ClassActivityPlacement.class));
    }

    @Test
    void learnerInventoryDoesNotExposeAnUnpublishedClassDraft() {
        when(allocations.requireLearnerAllocation("allocation-1", "student-1")).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1").build());
        when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(ClassActivityPlacement.class)))
                .thenReturn(List.of(ClassActivityPlacement.builder().assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("draft").build()));
        when(mongo.findById("draft", Quiz.class)).thenReturn(Quiz.builder().visible(false).build());
        assertThat(service.listForLearner("class-1", "allocation-1", "student-1")).isEmpty();
    }

    @Test
    void createsClassPlacementOnlyForNodeInCurrentPublishedAndOwnedQuiz() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1")
                        .roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1")
                .nodes(List.of(Node.builder().nodeId("published-node").build())).build());
        when(mongo.findById("quiz-1", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.insert(any(ClassActivityPlacement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.place("class-1", "allocation-1", new ClassActivityPlacementRequest(
                "create-quiz-1", RoadmapActivityAttachment.Scope.NODE, "published-node", RoadmapActivityAttachment.AssetType.QUIZ,
                "quiz-1", 2), "teacher-1");

        assertThat(result.getAllocationId()).isEqualTo("allocation-1");
        assertThat(result.getRoadmapId()).isEqualTo("roadmap-1");
        assertThat(result.getNodeId()).isEqualTo("published-node");
        verify(mongo).insert(any(ClassActivityPlacement.class));
    }

    @Test
    void rejectsNodeMissingFromPublished() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1")
                        .roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder()
                .roadmapId("roadmap-1").nodes(List.of()).build());

        assertThatThrownBy(() -> service.place("class-1", "allocation-1", new ClassActivityPlacementRequest(
                "create-bad-node", RoadmapActivityAttachment.Scope.NODE, "draft-only-node", RoadmapActivityAttachment.AssetType.QUIZ,
                "quiz-1", 0), "teacher-1")).isInstanceOf(AppException.class);
        verify(mongo, never()).save(any(ClassActivityPlacement.class));
    }

    @Test
    void createsRoadmapScopedClassPlacementForQuiz() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1")
                        .roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1")
                .nodes(List.of()).build());
        when(mongo.findById("quiz-1", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.insert(any(ClassActivityPlacement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.place("class-1", "allocation-1", new ClassActivityPlacementRequest(
                "create-roadmap", RoadmapActivityAttachment.Scope.ROADMAP, null, RoadmapActivityAttachment.AssetType.QUIZ,
                "quiz-1", 0), "teacher-1");
        assertThat(result.getScope()).isEqualTo(RoadmapActivityAttachment.Scope.ROADMAP);
        assertThat(result.getNodeId()).isNull();
    }

    @Test
    void createsFlashcardPlacementAtRoadmapScope() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1")
                        .roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1")
                .nodes(List.of(Node.builder().nodeId("node-1").build())).build());
        when(mongo.findById("set-1", FlashcardSet.class)).thenReturn(FlashcardSet.builder().teacherId("teacher-1").visible(true).build());
        when(mongo.insert(any(ClassActivityPlacement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.place("class-1", "allocation-1", new ClassActivityPlacementRequest(
                "create-flashcard", RoadmapActivityAttachment.Scope.ROADMAP, null, RoadmapActivityAttachment.AssetType.FLASHCARD,
                "set-1", 0), "teacher-1");

        assertThat(result.getAssetType()).isEqualTo(RoadmapActivityAttachment.AssetType.FLASHCARD);
        assertThat(result.getScope()).isEqualTo(RoadmapActivityAttachment.Scope.ROADMAP);
        assertThat(result.getNodeId()).isNull();
    }

    @Test
    void replaysClassPlacementCreateWithSameRequestIdWithoutDuplicatingIt() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1")
                        .roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1")
                .nodes(List.of(Node.builder().nodeId("node-1").build())).build());
        when(mongo.findById("quiz-1", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.insert(any(ClassActivityPlacement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var request = new ClassActivityPlacementRequest("request-replay", RoadmapActivityAttachment.Scope.NODE,
                "node-1", RoadmapActivityAttachment.AssetType.QUIZ, "quiz-1", 0);
        var first = service.place("class-1", "allocation-1", request, "teacher-1");
        when(mongo.findById(first.getId(), ClassActivityPlacement.class)).thenReturn(first);
        var replay = service.place("class-1", "allocation-1", request, "teacher-1");

        assertThat(replay.getId()).isEqualTo(first.getId());
        verify(mongo, times(1)).insert(any(ClassActivityPlacement.class));
    }

    @Test
    void rejectsReusingClassCreateRequestIdWithDifferentPayloadFingerprint() {
        String placementId = java.util.UUID.nameUUIDFromBytes("allocation-1\u0000create\u0000request-1"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        when(mongo.findById(placementId, ClassActivityPlacement.class)).thenReturn(ClassActivityPlacement.builder()
                .id(placementId).creationRequestId("request-1").creationRequestFingerprint("original-payload")
                .allocationId("allocation-1").assetType(RoadmapActivityAttachment.AssetType.QUIZ)
                .scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node-1").createdBy("teacher-1").build());

        assertThatThrownBy(() -> service.findCreateReplay("allocation-1", "request-1",
                RoadmapActivityAttachment.AssetType.QUIZ, "node-1", "teacher-1", "changed-payload"))
                .isInstanceOf(AppException.class);
    }

    @Test
    void learnerReadsOnlyThePlacementListForTheirOwnAllocation() {
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1").build());
        when(mongo.findById("quiz-1", Quiz.class)).thenReturn(Quiz.builder().visible(true).build());
        when(mongo.findById("quiz-2", Quiz.class)).thenReturn(Quiz.builder().visible(true).build());
        when(allocations.requireLearnerAllocation("allocation-1", "student-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(allocations.requireLearnerAllocation("allocation-2", "student-2"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-2").classId("class-2").roadmapId("roadmap-1").build());
        when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(ClassActivityPlacement.class)))
                .thenReturn(List.of(ClassActivityPlacement.builder().allocationId("allocation-1").assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-1").build()))
                .thenReturn(List.of(ClassActivityPlacement.builder().allocationId("allocation-2").assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-2").build()));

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
        var revision = java.time.Instant.parse("2026-11-02T00:00:00Z");
        var allocation = ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build();
        var oldPlacement = ClassActivityPlacement.builder().id("placement-1").logicalActivityId("activity-1")
                .allocationId("allocation-1").roadmapId("roadmap-1").scope(RoadmapActivityAttachment.Scope.ROADMAP)
                .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-old").updatedAt(revision).active(true).build();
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
                new PatchClassActivityPlacementRequest("req-1", "quiz-old", "quiz-new", revision), "teacher-1");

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
                        .assetId("quiz-old").updatedAt(java.time.Instant.parse("2026-11-02T00:00:00Z")).active(true).build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1").build());
        when(mongo.findById("quiz-new", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.findAndModify(any(org.springframework.data.mongodb.core.query.Query.class), any(), any(),
                eq(ClassActivityPlacement.class))).thenReturn(null);

        assertThatThrownBy(() -> service.replaceAsset("class-1", "allocation-1", "placement-1",
                new PatchClassActivityPlacementRequest("req-race", "quiz-old", "quiz-new", java.time.Instant.parse("2026-11-02T00:00:00Z")), "teacher-1"))
                .isInstanceOf(AppException.class);
    }

    @Test
    void rejectsPlacementPatchWhenThePreviewRevisionIsStale() {
        var currentRevision = java.time.Instant.parse("2026-11-02T00:00:02Z");
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1")).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(mongo.findOne(any(org.springframework.data.mongodb.core.query.Query.class), eq(ClassActivityPlacement.class)))
                .thenReturn(ClassActivityPlacement.builder().id("placement-1").allocationId("allocation-1")
                        .scope(RoadmapActivityAttachment.Scope.ROADMAP).assetType(RoadmapActivityAttachment.AssetType.QUIZ)
                        .assetId("quiz-old").updatedAt(currentRevision).active(true).build());

        assertThatThrownBy(() -> service.replaceAsset("class-1", "allocation-1", "placement-1",
                new PatchClassActivityPlacementRequest("req-stale", "quiz-old", "quiz-new",
                        currentRevision.minusSeconds(1)), "teacher-1"))
                .isInstanceOf(AppException.class);

        verify(mongo, never()).findAndModify(any(org.springframework.data.mongodb.core.query.Query.class), any(), any(),
                eq(ClassActivityPlacement.class));
    }

    @Test
    void overridesSharedPublishedActivityOnlyForSelectedAllocationAndKeepsLogicalIdentity() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1")).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        var shared = RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                .scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node-1")
                .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-shared").position(3).build();
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1").publishEventId("event-1")
                .nodes(List.of(Node.builder().nodeId("node-1").build())).attachments(List.of(shared)).build());
        when(mongo.findById("quiz-copy", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.findOne(any(org.springframework.data.mongodb.core.query.Query.class), eq(ClassActivityPlacement.class)))
                .thenReturn(null);
        when(mongo.insert(any(ClassActivityPlacement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.overridePublishedActivity("class-1", "allocation-1", "activity-1",
                new OverridePublishedActivityRequest("request-1", "quiz-shared", "quiz-copy",
                        RoadmapActivityAttachment.AssetType.QUIZ, "event-1"), "teacher-1");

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

    @Test
    void sharedActivityOverridesRemainIndependentAcrossTwoClassAllocations() {
        when(allocations.requireTeacherAllocation("allocation-a", "teacher-1")).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation-a").classId("class-a").roadmapId("roadmap-1").build());
        when(allocations.requireTeacherAllocation("allocation-b", "teacher-1")).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation-b").classId("class-b").roadmapId("roadmap-1").build());
        var shared = RoadmapActivityAttachment.builder().logicalActivityId("activity-shared")
                .scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node-1")
                .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-shared").position(0).build();
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1")
                .publishEventId("event-1").nodes(List.of(Node.builder().nodeId("node-1").build()))
                .attachments(List.of(shared)).build());
        when(mongo.findById("quiz-a", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.findById("quiz-b", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.findOne(any(org.springframework.data.mongodb.core.query.Query.class), eq(ClassActivityPlacement.class)))
                .thenReturn(null);
        when(mongo.insert(any(ClassActivityPlacement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var classA = service.overridePublishedActivity("class-a", "allocation-a", "activity-shared",
                new OverridePublishedActivityRequest("request-a", "quiz-shared", "quiz-a",
                        RoadmapActivityAttachment.AssetType.QUIZ, "event-1"), "teacher-1");
        var classB = service.overridePublishedActivity("class-b", "allocation-b", "activity-shared",
                new OverridePublishedActivityRequest("request-b", "quiz-shared", "quiz-b",
                        RoadmapActivityAttachment.AssetType.QUIZ, "event-1"), "teacher-1");

        assertThat(classA.getAllocationId()).isEqualTo("allocation-a");
        assertThat(classA.getAssetId()).isEqualTo("quiz-a");
        assertThat(classB.getAllocationId()).isEqualTo("allocation-b");
        assertThat(classB.getAssetId()).isEqualTo("quiz-b");
        assertThat(classA.getId()).isNotEqualTo(classB.getId());
        verify(mongo, times(2)).insert(any(ClassActivityPlacement.class));
    }

    @Test
    void rejectsClassOverrideWhenThePublishedPreviewEventIsStale() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1")).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder()
                .roadmapId("roadmap-1").publishEventId("event-2").build());

        assertThatThrownBy(() -> service.overridePublishedActivity("class-1", "allocation-1", "activity-1",
                new OverridePublishedActivityRequest("request-stale", "quiz-old", "quiz-new",
                        RoadmapActivityAttachment.AssetType.QUIZ, "event-1"), "teacher-1"))
                .isInstanceOf(AppException.class);

        verify(mongo, never()).insert(any(ClassActivityPlacement.class));
    }
}
