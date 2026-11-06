package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.config.aop.context.RoadmapContext;
import com.techmap.roadmap.dto.request.roadmap.DuplicateRoadmapRequest;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import com.techmap.roadmap.service.PaymentRestClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class RoadmapDuplicationServiceTest {
    private final RoadMapRepository roadmaps = mock(RoadMapRepository.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final RoadmapDraftService drafts = mock(RoadmapDraftService.class);
    private final RoadmapVersionService published = mock(RoadmapVersionService.class);
    private final RoadmapFileReferenceClient fileReferences = mock(RoadmapFileReferenceClient.class);
    private final PaymentRestClient paymentRestClient = mock(PaymentRestClient.class);
    private final RoadmapDuplicationService service = new RoadmapDuplicationService(roadmaps, mongo, drafts, published,
            fileReferences, paymentRestClient);

    RoadmapDuplicationServiceTest() {
        when(paymentRestClient.getPlanLimits()).thenReturn(new PlanLimitsResponse(5, 1));
    }

    @AfterEach
    void clearContext() { RoadmapContext.clear(); }

    @Test
    void duplicatesPublishedAsAnIndependentUnpublishedRoadmap() {
        RoadMap source = RoadMap.builder().ownerId("teacher-1").name("Source").description("Description")
                .nodes(List.of(Node.builder().nodeId("node-old").label("Topic").build()))
                .edges(List.of()).build();
        source.setId("source-1");
        RoadmapContext.setRoadmap(source);
        when(published.getCurrent("source-1")).thenReturn(RoadmapPublishedResponse.builder()
                .roadmapId("source-1").publishEventId("event-1").name("Published title")
                .description("Published description")
                .nodes(List.of(Node.builder().nodeId("node-old").label("Topic").build()))
                .edges(List.of()).build());
        when(roadmaps.save(any(RoadMap.class))).thenAnswer(invocation -> {
            RoadMap copy = invocation.getArgument(0);
            copy.setId("copy-1");
            return copy;
        });

        var result = service.duplicate("source-1", new DuplicateRoadmapRequest("Named copy", "PUBLISHED", "request-1", null, null), "teacher-1");

        assertThat(result.getId()).isEqualTo("copy-1");
        assertThat(result.getName()).isEqualTo("Named copy");
        verify(mongo).insert(any(com.techmap.roadmap.entity.RoadmapDraft.class));
        var insertedDraft = insertedDraft();
        assertThat(insertedDraft.getRoadmapId()).isEqualTo("copy-1");
        assertThat(insertedDraft.getName()).isEqualTo("Named copy");
        assertThat(insertedDraft.getBasePublishEventId()).isNull();
        verify(roadmaps).save(argThat(copy -> copy.getOwnerId().equals("teacher-1")
                && copy.getPermissions().isEmpty() && copy.getNodes().get(0).getNodeId().equals("node-old") == false));
        verifyNoInteractions(drafts);
        verify(published).getCurrent("source-1");
    }

    @Test
    void remapsEdgeEndpointsAndDoesNotCopySourceDraftIdentity() {
        RoadMap source = RoadMap.builder().ownerId("teacher-1").name("Source").description("Description").build();
        source.setId("source-2");
        RoadmapContext.setRoadmap(source);
        when(drafts.requireDraft("source-2")).thenReturn(com.techmap.roadmap.entity.RoadmapDraft.builder()
                .id("source-2").roadmapId("source-2").name("Source draft")
                .nodes(List.of(Node.builder().nodeId("a").label("A").build(), Node.builder().nodeId("b").label("B").build()))
                .edges(List.of(Edge.builder().edgeId("edge-old").source("a").target("b").build())).build());
        when(roadmaps.save(any(RoadMap.class))).thenAnswer(invocation -> {
            RoadMap copy = invocation.getArgument(0);
            copy.setId("copy-2");
            return copy;
        });

        service.duplicate("source-2", new DuplicateRoadmapRequest("Draft copy", "DRAFT", "request-2", null, 0L), "teacher-1");

        verify(roadmaps).save(argThat(copy -> {
            var nodes = copy.getNodes();
            var edge = copy.getEdges().get(0);
            return !nodes.get(0).getNodeId().equals("a") && !nodes.get(1).getNodeId().equals("b")
                    && !edge.getEdgeId().equals("edge-old")
                    && nodes.stream().anyMatch(node -> node.getNodeId().equals(edge.getSource()))
                    && nodes.stream().anyMatch(node -> node.getNodeId().equals(edge.getTarget()));
        }));
        verifyNoInteractions(published);
    }

    @Test
    void rejectsViewerEvenWhenRoadmapContextWasResolvedByAViewAccessCheck() {
        RoadMap source = RoadMap.builder().ownerId("owner").name("Source").permissions(List.of(
                RoadMapAccessPermission.builder().userId("viewer").permission(ERoadMapPermission.VIEW).build())).build();
        source.setId("source-view-only");
        RoadmapContext.setRoadmap(source);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.duplicate("source-view-only",
                new DuplicateRoadmapRequest("Copy", "PUBLISHED", "request-3", null, null), "viewer"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verifyNoInteractions(roadmaps, mongo, drafts, published);
    }

    @Test
    void remapsNodeAttachmentIdentityWhenDuplicatingDraft() {
        RoadMap source = RoadMap.builder().ownerId("teacher-1").name("Source").build();
        source.setId("source-3");
        RoadmapContext.setRoadmap(source);
        when(drafts.requireDraft("source-3")).thenReturn(com.techmap.roadmap.entity.RoadmapDraft.builder()
                .id("source-3").roadmapId("source-3").name("Source draft")
                .nodes(List.of(Node.builder().nodeId("node-3").label("Lesson").build())).edges(List.of())
                .attachments(List.of(RoadmapActivityAttachment.builder().logicalActivityId("activity-old")
                        .scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node-3")
                        .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-1").position(0).build()))
                .build());
        when(roadmaps.save(any(RoadMap.class))).thenAnswer(invocation -> {
            RoadMap copy = invocation.getArgument(0); copy.setId("copy-3"); return copy;
        });

        service.duplicate("source-3", new DuplicateRoadmapRequest("Copy", "DRAFT", "request-4", null, 0L), "teacher-1");

        verify(mongo).insert(any(com.techmap.roadmap.entity.RoadmapDraft.class));
        var copiedDraft = insertedDraft();
        RoadmapActivityAttachment attachment = copiedDraft.getAttachments().get(0);
        assertThat(attachment.getLogicalActivityId()).isNotEqualTo("activity-old");
        assertThat(attachment.getNodeId()).isNotEqualTo("node-3");
        assertThat(copiedDraft.getNodes()).anyMatch(node -> node.getNodeId().equals(attachment.getNodeId()));
        assertThat(attachment.getAssetId()).isEqualTo("quiz-1");
    }

    @Test
    void rejectsDraftCopyWhenTheCheckpointChangedAfterPreview() {
        RoadMap source = RoadMap.builder().ownerId("teacher-1").name("Source").build();
        source.setId("source-stale");
        RoadmapContext.setRoadmap(source);
        when(drafts.requireDraft("source-stale")).thenReturn(com.techmap.roadmap.entity.RoadmapDraft.builder()
                .id("source-stale").roadmapId("source-stale").checkpointId("checkpoint-5").checkpointSequence(5)
                .nodes(List.of()).edges(List.of()).build());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.duplicate("source-stale",
                new DuplicateRoadmapRequest("Copy", "DRAFT", "request-stale", "checkpoint-4", 4L), "teacher-1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);

        verifyNoInteractions(roadmaps, fileReferences);
        verify(mongo, never()).insert(any(com.techmap.roadmap.entity.RoadmapDuplicateRequest.class));
    }

    @Test
    void returnsTheSameRoadmapForACompletedDuplicateRetry() {
        Node fileNode = Node.builder().nodeId("node-source").resources(List.of(
                com.techmap.roadmap.entity.ResourceNode.builder().resourceId("resource-source").fileId("file-shared").build())).build();
        RoadMap source = RoadMap.builder().ownerId("teacher-1").name("Source").nodes(List.of(fileNode)).edges(List.of()).build();
        source.setId("source-retry");
        RoadmapContext.setRoadmap(source);
        when(published.getCurrent("source-retry")).thenReturn(RoadmapPublishedResponse.builder()
                .roadmapId("source-retry").publishEventId("event").nodes(List.of()).edges(List.of()).build());
        when(roadmaps.save(any(RoadMap.class))).thenAnswer(invocation -> {
            RoadMap copy = invocation.getArgument(0); copy.setId("copy-retry"); return copy;
        });
        var request = new DuplicateRoadmapRequest("Retry copy", "PUBLISHED", "request-retry", null, null);

        var first = service.duplicate("source-retry", request, "teacher-1");
        com.techmap.roadmap.entity.RoadmapDuplicateRequest receipt =
                org.mockito.Mockito.mockingDetails(mongo).getInvocations().stream()
                        .filter(invocation -> invocation.getMethod().getName().equals("insert"))
                        .map(invocation -> invocation.getArgument(0))
                        .filter(com.techmap.roadmap.entity.RoadmapDuplicateRequest.class::isInstance)
                        .map(com.techmap.roadmap.entity.RoadmapDuplicateRequest.class::cast).findFirst().orElseThrow();
        doThrow(new org.springframework.dao.DuplicateKeyException("retry")).when(mongo)
                .insert(any(com.techmap.roadmap.entity.RoadmapDuplicateRequest.class));
        when(mongo.findById(receipt.getId(), com.techmap.roadmap.entity.RoadmapDuplicateRequest.class)).thenReturn(receipt);

        var replay = service.duplicate("source-retry", request, "teacher-1");

        assertThat(replay.getId()).isEqualTo(first.getId());
        verify(roadmaps, times(1)).save(any(RoadMap.class));
        verify(mongo, times(1)).insert(any(com.techmap.roadmap.entity.RoadmapDraft.class));
    }

    @Test
    void rollsBackRoadmapAndStorageReferencesWhenDraftWriteFails() {
        Node fileNode = Node.builder().nodeId("node-source").resources(List.of(
                com.techmap.roadmap.entity.ResourceNode.builder().resourceId("resource-source").fileId("file-shared").build())).build();
        RoadMap source = RoadMap.builder().ownerId("teacher-1").name("Source").nodes(List.of(fileNode)).edges(List.of()).build();
        source.setId("source-failure");
        RoadmapContext.setRoadmap(source);
        when(published.getCurrent("source-failure")).thenReturn(RoadmapPublishedResponse.builder()
                .roadmapId("source-failure").publishEventId("event").nodes(List.of(fileNode)).edges(List.of()).build());
        when(roadmaps.save(any(RoadMap.class))).thenAnswer(invocation -> {
            RoadMap copy = invocation.getArgument(0); copy.setId("copy-failure"); return copy;
        });
        doThrow(new IllegalStateException("draft write failed")).when(mongo)
                .insert(any(com.techmap.roadmap.entity.RoadmapDraft.class));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.duplicate("source-failure",
                new DuplicateRoadmapRequest("Failure copy", "PUBLISHED", "request-failure", null, null), "teacher-1"))
                .isInstanceOf(IllegalStateException.class);

        verify(roadmaps).deleteById("copy-failure");
        verify(mongo).remove(any(org.springframework.data.mongodb.core.query.Query.class),
                eq(com.techmap.roadmap.entity.RoadmapDraft.class));
        verify(mongo).remove(any(org.springframework.data.mongodb.core.query.Query.class),
                eq(com.techmap.roadmap.entity.RoadmapDuplicateRequest.class));
        verify(fileReferences).grant("source-failure", "copy-failure", "teacher-1", List.of("file-shared"));
        verify(fileReferences).revoke("copy-failure", "teacher-1", List.of("file-shared"));
    }

    @Test
    void compensatesStorageReferencesWhenGrantResponseFailsAfterPossiblePartialWrite() {
        Node fileNode = Node.builder().nodeId("node-source").resources(List.of(
                com.techmap.roadmap.entity.ResourceNode.builder().resourceId("resource-source").fileId("file-shared").build())).build();
        RoadMap source = RoadMap.builder().ownerId("teacher-1").name("Source").nodes(List.of(fileNode)).edges(List.of()).build();
        source.setId("source-grant-failure");
        RoadmapContext.setRoadmap(source);
        when(published.getCurrent("source-grant-failure")).thenReturn(RoadmapPublishedResponse.builder()
                .roadmapId("source-grant-failure").publishEventId("event").nodes(List.of(fileNode)).edges(List.of()).build());
        when(roadmaps.save(any(RoadMap.class))).thenAnswer(invocation -> {
            RoadMap copy = invocation.getArgument(0); copy.setId("copy-grant-failure"); return copy;
        });
        doThrow(new IllegalStateException("storage response lost after write")).when(fileReferences)
                .grant("source-grant-failure", "copy-grant-failure", "teacher-1", List.of("file-shared"));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.duplicate("source-grant-failure",
                new DuplicateRoadmapRequest("Failure copy", "PUBLISHED", "request-grant-failure", null, null), "teacher-1"))
                .isInstanceOf(IllegalStateException.class);

        verify(fileReferences).revoke("copy-grant-failure", "teacher-1", List.of("file-shared"));
        verify(roadmaps).deleteById("copy-grant-failure");
        verify(mongo).remove(any(org.springframework.data.mongodb.core.query.Query.class),
                eq(com.techmap.roadmap.entity.RoadmapDuplicateRequest.class));
    }

    private com.techmap.roadmap.entity.RoadmapDraft insertedDraft() {
        return org.mockito.Mockito.mockingDetails(mongo).getInvocations().stream()
                .filter(invocation -> invocation.getMethod().getName().equals("insert"))
                .map(invocation -> invocation.getArgument(0))
                .filter(com.techmap.roadmap.entity.RoadmapDraft.class::isInstance)
                .map(com.techmap.roadmap.entity.RoadmapDraft.class::cast).findFirst().orElseThrow();
    }
}
