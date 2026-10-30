package com.techmap.roadmap.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.entity.RoadmapDraftCheckpoint;
import com.techmap.roadmap.entity.RoadmapPublishedVersion;
import com.techmap.roadmap.entity.RoadmapPublishEvent;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.learning.entity.Quiz;
import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import org.mockito.ArgumentCaptor;

class RoadmapVersionServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RoadmapVersionService service = new RoadmapVersionService(mongo, redis, new ObjectMapper());

    @Test
    void readsClassLegacyPublicationWithoutPublishingOrReadingDraft() {
        var legacy = new com.techmap.classes.PublishedVersion();
        legacy.setId("legacy-publication");
        legacy.setRoadmapId("r1");
        legacy.setOwnerId("teacher-1");
        legacy.setName("Previously published title");
        legacy.setPublishedAt(java.time.Instant.parse("2026-10-20T00:00:00Z"));
        legacy.setNodes(java.util.List.of(Node.builder().nodeId("published-node").build()));
        legacy.setEdges(java.util.List.of());
        when(mongo.findOne(any(Query.class), eq(com.techmap.classes.PublishedVersion.class))).thenReturn(legacy);

        var result = service.getCurrent("r1");

        assertThat(result.roadmapId()).isEqualTo("r1");
        assertThat(result.name()).isEqualTo("Previously published title");
        assertThat(result.nodes()).extracting(Node::getNodeId).containsExactly("published-node");
        assertThat(result.publishedBy()).isEqualTo("teacher-1");
        assertThat(result.publishedAt()).isEqualTo(legacy.getPublishedAt());
        assertThat(result.publishEventId()).isNull();
        assertThat(result.checkpointId()).isNull();
        assertThat(result.attachments()).isEmpty();
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).findOne(query.capture(), eq(com.techmap.classes.PublishedVersion.class));
        assertThat(query.getValue().getQueryObject().getString("roadmapId")).isEqualTo("r1");
        assertThat(query.getValue().getSortObject()).containsEntry("publishedAt", -1).containsEntry("_id", -1);
        verify(mongo).findById("r1", RoadmapPublishedCurrent.class);
        verify(mongo).findOne(any(Query.class), eq(RoadmapPublishedVersion.class));
        verifyNoMoreInteractions(mongo);
        verifyNoInteractions(redis);
    }

    @Test
    void currentPublicationTakesPriorityOverBothLegacyCollections() {
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(
                RoadmapPublishedCurrent.builder().roadmapId("r1").name("Current").build());

        assertThat(service.getCurrent("r1").name()).isEqualTo("Current");

        verify(mongo).findById("r1", RoadmapPublishedCurrent.class);
        verifyNoMoreInteractions(mongo);
    }

    @Test
    void roadmapLegacyPublicationTakesPriorityOverClassLegacyCollection() {
        when(mongo.findOne(any(Query.class), eq(RoadmapPublishedVersion.class))).thenReturn(
                RoadmapPublishedVersion.builder().roadmapId("r1").name("Roadmap publication").build());

        assertThat(service.getCurrent("r1").name()).isEqualTo("Roadmap publication");

        verify(mongo, never()).findOne(any(Query.class), eq(com.techmap.classes.PublishedVersion.class));
    }

    @Test
    void missingPublicationStillReturnsNotFoundWithoutReadingDraft() {
        assertThatThrownBy(() -> service.getCurrent("unpublished"))
                .isInstanceOfSatisfying(AppException.class, error -> assertThat(error.getErrorCode())
                        .isEqualTo(com.techmap.shared.exception.ErrorCode.ROADMAP_VERSION_NOT_FOUND));
        verify(mongo).findById("unpublished", RoadmapPublishedCurrent.class);
        verify(mongo).findOne(any(Query.class), eq(RoadmapPublishedVersion.class));
        verify(mongo).findOne(any(Query.class), eq(com.techmap.classes.PublishedVersion.class));
        verifyNoMoreInteractions(mongo);
    }

    @Test
    void publishesCurrentSnapshotWithoutCreatingSelectableVersionHistory() {
        RoadmapDraftCheckpoint checkpoint = RoadmapDraftCheckpoint.builder()
                .id("r1:publish-current-1").roadmapId("r1").publishRequestId("publish-current-1")
                .checkpointId("r1:12").checkpointSequence(12).name("Current title")
                .nodes(java.util.List.of(Node.builder().nodeId("n1").label("New node").build()))
                .edges(java.util.List.of())
                .attachments(java.util.List.of(RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                        .scope(RoadmapActivityAttachment.Scope.NODE).nodeId("n1")
                        .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-1").position(0).build()))
                .build();
        when(mongo.findById("r1:publish-current-1", RoadmapPublishEvent.class)).thenReturn(null);
        when(mongo.findById("r1:publish-current-1", RoadmapDraftCheckpoint.class)).thenReturn(checkpoint);
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(null);
        when(mongo.insert(any())).thenAnswer(invocation -> {
            Object document = invocation.getArgument(0);
            return document instanceof RoadmapPublishedCurrent ? document : null;
        });

        var result = service.publishCurrent("r1", "publish-current-1", "teacher-1");

        assertThat(result.roadmapId()).isEqualTo("r1");
        assertThat(result.publishEventId()).isNotBlank();
        assertThat(result.name()).isEqualTo("Current title");
        assertThat(result.nodes()).extracting(Node::getNodeId).containsExactly("n1");
        ArgumentCaptor<Object> inserted = ArgumentCaptor.forClass(Object.class);
        verify(mongo, times(2)).insert(inserted.capture());
        assertThat(inserted.getAllValues()).anySatisfy(document -> {
            assertThat(document).isInstanceOf(RoadmapPublishedCurrent.class);
            var current = (RoadmapPublishedCurrent) document;
            assertThat(current.getRoadmapId()).isEqualTo("r1");
            assertThat(current.getCheckpointId()).isEqualTo("r1:12");
            assertThat(current.getAttachments()).hasSize(1);
            assertThat(current.getLastPublishDeliveryStatus()).isEqualTo("PENDING");
            assertThat(current.getOutboxEntries()).singleElement().satisfies(event -> {
                assertThat(event.getId()).isEqualTo("r1:publish-current-1");
                assertThat(event.getDeliveryStatus()).isEqualTo("PENDING");
                assertThat(event.getChanges()).anyMatch(change -> "ROADMAP_PUBLISHED".equals(change.getType()));
                assertThat(event.getChanges()).anyMatch(change -> "ACTIVITY_ADDED".equals(change.getType())
                        && "activity-1".equals(change.getLogicalId()));
            });
        });
        assertThat(inserted.getAllValues()).anySatisfy(document -> {
            assertThat(document).isInstanceOf(RoadmapPublishEvent.class);
            var event = (RoadmapPublishEvent) document;
            assertThat(event.getId()).isEqualTo("r1:publish-current-1");
            assertThat(event.getChanges()).anyMatch(change -> "ROADMAP_PUBLISHED".equals(change.getType()));
            assertThat(event.getChanges()).anyMatch(change -> "ACTIVITY_ADDED".equals(change.getType()));
        });
        assertThat(inserted.getAllValues()).noneMatch(RoadmapPublishedVersion.class::isInstance);
    }

    @Test
    void refusesPublishUntilRemovedNodePlacementHasAnExplicitResolution() {
        RoadmapDraftCheckpoint checkpoint = RoadmapDraftCheckpoint.builder().id("r1:publish-placement")
                .roadmapId("r1").publishRequestId("publish-placement").checkpointId("cp-2").checkpointSequence(2)
                .nodes(java.util.List.of(Node.builder().nodeId("kept-node").label("Kept").build()))
                .edges(java.util.List.of()).attachments(java.util.List.of()).build();
        ClassActivityPlacement orphan = ClassActivityPlacement.builder().id("placement-1").roadmapId("r1")
                .allocationId("allocation-1").scope(RoadmapActivityAttachment.Scope.NODE).nodeId("removed-node")
                .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-1").active(true).build();
        when(mongo.findById("r1:publish-placement", RoadmapPublishEvent.class)).thenReturn(null);
        when(mongo.findById("r1:publish-placement", RoadmapDraftCheckpoint.class)).thenReturn(checkpoint);
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(null);
        when(mongo.find(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(java.util.List.of(orphan));

        assertThatThrownBy(() -> service.publishCurrent("r1", "publish-placement", "teacher-1", java.util.Map.of(), java.util.Map.of()))
                .isInstanceOf(AppException.class)
                .hasMessageContaining("Resolve class-only activities");
        verify(mongo, never()).insert(any(RoadmapPublishedCurrent.class));
    }

    @Test
    void persistsAllocationSpecificHideChoiceWithPublishedSnapshot() {
        RoadmapDraftCheckpoint checkpoint = RoadmapDraftCheckpoint.builder().id("r1:publish-hide")
                .roadmapId("r1").publishRequestId("publish-hide").checkpointId("cp-2").checkpointSequence(2)
                .nodes(java.util.List.of(Node.builder().nodeId("kept-node").label("Kept").build()))
                .edges(java.util.List.of()).attachments(java.util.List.of()).build();
        ClassActivityPlacement orphan = ClassActivityPlacement.builder().id("placement-1").roadmapId("r1")
                .allocationId("allocation-1").scope(RoadmapActivityAttachment.Scope.NODE).nodeId("removed-node")
                .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-1").active(true).build();
        when(mongo.findById("r1:publish-hide", RoadmapPublishEvent.class)).thenReturn(null);
        when(mongo.findById("r1:publish-hide", RoadmapDraftCheckpoint.class)).thenReturn(checkpoint);
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(null);
        when(mongo.find(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(java.util.List.of(orphan));
        when(mongo.findById("allocation-1", ClassRoadmapAllocation.class)).thenReturn(
                ClassRoadmapAllocation.builder().id("allocation-1").roadmapId("r1").build());
        when(mongo.insert(any(RoadmapPublishedCurrent.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.publishCurrent("r1", "publish-hide", "teacher-1", java.util.Map.of(), java.util.Map.of("placement-1",
                new com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.PlacementResolution(
                        "allocation-1", com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.PlacementAction.HIDE, null)));

        ArgumentCaptor<Object> inserted = ArgumentCaptor.forClass(Object.class);
        verify(mongo, atLeastOnce()).insert(inserted.capture());
        assertThat(inserted.getAllValues()).filteredOn(RoadmapPublishedCurrent.class::isInstance)
                .extracting(RoadmapPublishedCurrent.class::cast).anySatisfy(current ->
                        assertThat(current.getPlacementResolutions()).anySatisfy(resolution -> {
                            assertThat(resolution.getPlacementId()).isEqualTo("placement-1");
                            assertThat(resolution.getAllocationId()).isEqualTo("allocation-1");
                            assertThat(resolution.getAction()).isEqualTo("HIDE");
                        }));
    }

    @Test
    void refusesToPublishWhenDraftBaselineIsBehindCurrentPublished() {
        RoadmapDraftCheckpoint checkpoint = RoadmapDraftCheckpoint.builder()
                .id("r1:publish-stale").roadmapId("r1").publishRequestId("publish-stale")
                .checkpointId("r1:13").checkpointSequence(13).name("Stale draft").build();
        RoadmapPublishedCurrent current = RoadmapPublishedCurrent.builder()
                .roadmapId("r1").publishEventId("publish-event-new").build();
        RoadmapDraft draft = RoadmapDraft.builder().id("r1").roadmapId("r1")
                .basePublishEventId("publish-event-old").build();
        when(mongo.findById("r1:publish-stale", RoadmapPublishEvent.class)).thenReturn(null);
        when(mongo.findById("r1:publish-stale", RoadmapDraftCheckpoint.class)).thenReturn(checkpoint);
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(current);
        when(mongo.findById("r1", RoadmapDraft.class)).thenReturn(draft);

        assertThatThrownBy(() -> service.publishCurrent("r1", "publish-stale", "teacher-1"))
                .isInstanceOf(AppException.class);
        verify(mongo, never()).insert(any(RoadmapPublishedCurrent.class));
        verify(mongo, never()).insert(any(RoadmapPublishEvent.class));
    }

    @Test
    void refusesToPublishPatchedAttachmentUntilTeacherChoosesResolution() {
        var oldAsset = RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                .scope(RoadmapActivityAttachment.Scope.ROADMAP).assetType(RoadmapActivityAttachment.AssetType.QUIZ)
                .assetId("quiz-old").position(0).build();
        var newAsset = RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                .scope(RoadmapActivityAttachment.Scope.ROADMAP).assetType(RoadmapActivityAttachment.AssetType.QUIZ)
                .assetId("quiz-new").position(0).build();
        var base = RoadmapPublishedCurrent.OutboxEntry.builder().id("base-entry").publishedEventId("event-base")
                .checkpointId("cp-base").build();
        var patch = RoadmapPublishedCurrent.OutboxEntry.builder().id("patch-entry").eventType("ACTIVITY_PATCH")
                .publishedEventId("event-patch").previousPublishEventId("event-base")
                .changes(java.util.List.of(RoadmapPublishEvent.Change.builder().type("ACTIVITY_UPDATED")
                        .logicalId("activity-1").assetIdBefore("quiz-old").assetIdAfter("quiz-new").build())).build();
        var current = RoadmapPublishedCurrent.builder().roadmapId("r1").publishEventId("event-patch")
                .checkpointId("cp-base").attachments(java.util.List.of(newAsset))
                .outboxEntries(java.util.List.of(base, patch)).build();
        var checkpoint = RoadmapDraftCheckpoint.builder().id("r1:publish-conflict").roadmapId("r1")
                .publishRequestId("publish-conflict").checkpointId("cp-next").basePublishEventId("event-base")
                .attachments(new java.util.ArrayList<>(java.util.List.of(oldAsset))).build();
        when(mongo.findById("r1:publish-conflict", RoadmapPublishEvent.class)).thenReturn(null);
        when(mongo.findById("r1:publish-conflict", RoadmapDraftCheckpoint.class)).thenReturn(checkpoint);
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(current);
        when(mongo.findById("r1", RoadmapDraft.class)).thenReturn(RoadmapDraft.builder().id("r1")
                .roadmapId("r1").basePublishEventId("event-base").build());

        assertThatThrownBy(() -> service.publishCurrent("r1", "publish-conflict", "teacher-1"))
                .isInstanceOf(AppException.class);
        verify(mongo, never()).findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(RoadmapPublishedCurrent.class));
    }

    @Test
    void exposesCurrentDraftAttachmentConflictByLogicalId() {
        var oldAsset = RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                .scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node-1")
                .assetType(RoadmapActivityAttachment.AssetType.ASSIGNMENT).assetId("assignment-old").build();
        var newAsset = RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                .scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node-1")
                .assetType(RoadmapActivityAttachment.AssetType.ASSIGNMENT).assetId("assignment-new").build();
        var current = RoadmapPublishedCurrent.builder().roadmapId("r1").publishEventId("event-patch")
                .attachments(java.util.List.of(newAsset)).outboxEntries(java.util.List.of(
                        RoadmapPublishedCurrent.OutboxEntry.builder().publishedEventId("event-base").build(),
                        RoadmapPublishedCurrent.OutboxEntry.builder().eventType("ACTIVITY_PATCH")
                                .publishedEventId("event-patch").changes(java.util.List.of(
                                        RoadmapPublishEvent.Change.builder().type("ACTIVITY_UPDATED")
                                                .logicalId("activity-1").build())).build())).build();
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(current);
        when(mongo.findById("r1", RoadmapDraft.class)).thenReturn(RoadmapDraft.builder().id("r1")
                .basePublishEventId("event-base").attachments(java.util.List.of(oldAsset)).build());

        var conflicts = service.getAttachmentConflicts("r1");

        assertThat(conflicts).singleElement().satisfies(conflict -> {
            assertThat(conflict.logicalActivityId()).isEqualTo("activity-1");
            assertThat(conflict.draftAssetId()).isEqualTo("assignment-old");
            assertThat(conflict.publishedAssetId()).isEqualTo("assignment-new");
        });
    }

    @ParameterizedTest
    @EnumSource(com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.ConflictResolution.class)
    void resolvesPublishedAttachmentConflictWhenPublishingUnrelatedDraftChanges(
            com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.ConflictResolution choice) {
        var draftAsset = RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                .scope(RoadmapActivityAttachment.Scope.ROADMAP).assetType(RoadmapActivityAttachment.AssetType.QUIZ)
                .assetId("quiz-old").position(0).build();
        var publishedAsset = RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                .scope(RoadmapActivityAttachment.Scope.ROADMAP).assetType(RoadmapActivityAttachment.AssetType.QUIZ)
                .assetId("quiz-new").position(0).build();
        var base = RoadmapPublishedCurrent.OutboxEntry.builder().id("base-entry").publishedEventId("event-base")
                .checkpointId("cp-base").build();
        var patch = RoadmapPublishedCurrent.OutboxEntry.builder().id("patch-entry").eventType("ACTIVITY_PATCH")
                .publishedEventId("event-patch").previousPublishEventId("event-base")
                .changes(java.util.List.of(RoadmapPublishEvent.Change.builder().type("ACTIVITY_UPDATED")
                        .logicalId("activity-1").build())).build();
        var current = RoadmapPublishedCurrent.builder().roadmapId("r1").publishEventId("event-patch")
                .checkpointId("cp-base").name("Published").attachments(java.util.List.of(publishedAsset))
                .outboxEntries(java.util.List.of(base, patch)).build();
        var checkpoint = RoadmapDraftCheckpoint.builder().id("r1:publish-resolved").roadmapId("r1")
                .publishRequestId("publish-resolved").checkpointId("cp-next").basePublishEventId("event-base")
                .name("Draft title").attachments(new java.util.ArrayList<>(java.util.List.of(draftAsset))).build();
        var draft = RoadmapDraft.builder().id("r1").roadmapId("r1").basePublishEventId("event-base").build();
        when(mongo.findById("r1:publish-resolved", RoadmapPublishEvent.class)).thenReturn(null);
        when(mongo.findById("r1:publish-resolved", RoadmapDraftCheckpoint.class)).thenReturn(checkpoint);
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(current);
        when(mongo.findById("r1", RoadmapDraft.class)).thenReturn(draft);
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(RoadmapPublishedCurrent.class))).thenReturn(current);

        service.publishCurrent("r1", "publish-resolved", "teacher-1", java.util.Map.of("activity-1", choice));

        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).findAndModify(any(Query.class), update.capture(), any(FindAndModifyOptions.class),
                eq(RoadmapPublishedCurrent.class));
        var set = (java.util.Map<?, ?>) update.getValue().getUpdateObject().get("$set");
        var savedAttachments = (java.util.List<RoadmapActivityAttachment>) set.get("attachments");
        assertThat(savedAttachments).singleElement().extracting(RoadmapActivityAttachment::getAssetId)
                .isEqualTo(choice == com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.ConflictResolution.KEEP_PUBLISHED
                        ? "quiz-new" : "quiz-old");
    }

    @Test
    void rejectsCheckpointWithEdgeEndpointOutsideGraphBeforePublishing() {
        RoadmapDraftCheckpoint checkpoint = RoadmapDraftCheckpoint.builder()
                .id("r1:publish-invalid").roadmapId("r1").publishRequestId("publish-invalid")
                .checkpointId("r1:14").checkpointSequence(14).name("Invalid graph")
                .nodes(java.util.List.of(Node.builder().nodeId("n1").label("Node").build()))
                .edges(java.util.List.of(com.techmap.roadmap.entity.Edge.builder()
                        .edgeId("edge-1").source("n1").target("missing").build())).build();
        when(mongo.findById("r1:publish-invalid", RoadmapPublishEvent.class)).thenReturn(null);
        when(mongo.findById("r1:publish-invalid", RoadmapDraftCheckpoint.class)).thenReturn(checkpoint);
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(null);

        assertThatThrownBy(() -> service.publishCurrent("r1", "publish-invalid", "teacher-1"))
                .isInstanceOf(AppException.class);
        verify(mongo, never()).insert(any(RoadmapPublishedCurrent.class));
        verify(mongo, never()).insert(any(RoadmapPublishEvent.class));
    }

    @Test
    void patchesExactlyOnePublishedAttachmentWithExpectedStateAndOutbox() {
        var oldAttachment = RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                .scope(RoadmapActivityAttachment.Scope.NODE).nodeId("n1")
                .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-old").position(0).build();
        RoadmapPublishedCurrent current = RoadmapPublishedCurrent.builder().roadmapId("r1")
                .publishEventId("event-1").checkpointId("cp-1").checkpointSequence(10)
                .nodes(java.util.List.of(Node.builder().nodeId("n1").label("Node").build()))
                .edges(java.util.List.of()).attachments(java.util.List.of(oldAttachment)).build();
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(current);
        when(mongo.findById("quiz-new", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").title("New quiz").build());
        when(mongo.findById("quiz-old", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").title("Old quiz").build());
        when(mongo.findById("r1:activity-patch:request-1", RoadmapPublishEvent.class)).thenReturn(null);
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(RoadmapPublishedCurrent.class))).thenAnswer(invocation -> invocation.<RoadmapPublishedCurrent>getArgument(2) == null ? null
                : RoadmapPublishedCurrent.builder().roadmapId("r1").publishEventId("event-2").checkpointId("cp-1")
                .checkpointSequence(10).attachments(java.util.List.of(RoadmapActivityAttachment.builder()
                        .logicalActivityId("activity-1").scope(RoadmapActivityAttachment.Scope.NODE).nodeId("n1")
                        .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-new").position(0).build()))
                .outboxEntries(java.util.List.of(RoadmapPublishedCurrent.OutboxEntry.builder()
                        .id("r1:activity-patch:request-1").roadmapId("r1").publishRequestId("activity-patch:request-1")
                        .eventType("ACTIVITY_PATCH").previousPublishEventId("event-1")
                        .changes(java.util.List.of(RoadmapPublishEvent.Change.builder().type("ACTIVITY_UPDATED")
                                .logicalId("activity-1").assetIdBefore("quiz-old").assetIdAfter("quiz-new")
                                .titleBefore("Old quiz").titleAfter("New quiz").build())).build())).build());

        var result = service.replaceCurrentActivity("r1", new com.techmap.roadmap.dto.request.roadmap.ReplacePublishedActivityRequest(
                "request-1", "event-1", "activity-1", "quiz-old", RoadmapActivityAttachment.AssetType.QUIZ, "quiz-new"), "teacher-1");

        assertThat(result.publishEventId()).isEqualTo("event-2");
        assertThat(result.attachments()).singleElement().satisfies(item -> assertThat(item.getAssetId()).isEqualTo("quiz-new"));
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).findAndModify(any(Query.class), update.capture(), any(FindAndModifyOptions.class), eq(RoadmapPublishedCurrent.class));
        assertThat(update.getValue().getUpdateObject().get("$set").toString()).contains("attachments", "outboxEntries");
    }

    @Test
    void directPatchRejectsStalePublishedEventWithoutWriting() {
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(
                RoadmapPublishedCurrent.builder().roadmapId("r1").publishEventId("event-new").build());
        assertThatThrownBy(() -> service.replaceCurrentActivity("r1",
                new com.techmap.roadmap.dto.request.roadmap.ReplacePublishedActivityRequest(
                        "request-2", "event-old", "activity-1", "quiz-old",
                        RoadmapActivityAttachment.AssetType.QUIZ, "quiz-new"), "teacher-1"))
                .isInstanceOf(AppException.class);
        verify(mongo, never()).findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(RoadmapPublishedCurrent.class));
    }

    @Test
    void directPatchReportsCasConflictAndDoesNotCreateSuccessEvent() {
        RoadmapPublishedCurrent current = RoadmapPublishedCurrent.builder().roadmapId("r1").publishEventId("event-1")
                .attachments(java.util.List.of(RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                        .scope(RoadmapActivityAttachment.Scope.ROADMAP).assetType(RoadmapActivityAttachment.AssetType.QUIZ)
                        .assetId("quiz-old").position(0).build())).build();
        when(mongo.findById("r1", RoadmapPublishedCurrent.class)).thenReturn(current);
        when(mongo.findById("quiz-new", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(RoadmapPublishedCurrent.class))).thenReturn(null);

        assertThatThrownBy(() -> service.replaceCurrentActivity("r1",
                new com.techmap.roadmap.dto.request.roadmap.ReplacePublishedActivityRequest(
                        "request-race", "event-1", "activity-1", "quiz-old",
                        RoadmapActivityAttachment.AssetType.QUIZ, "quiz-new"), "teacher-1"))
                .isInstanceOf(AppException.class);
        verify(mongo, never()).insert(any(RoadmapPublishEvent.class));
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class));
    }
}
