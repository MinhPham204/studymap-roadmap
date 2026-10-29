package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.config.aop.context.RoadmapContext;
import com.techmap.roadmap.dto.request.roadmap.DuplicateRoadmapRequest;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RoadmapDuplicationServiceTest {
    private final RoadMapRepository roadmaps = mock(RoadMapRepository.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final RoadmapDraftService drafts = mock(RoadmapDraftService.class);
    private final RoadmapVersionService published = mock(RoadmapVersionService.class);
    private final RoadmapDuplicationService service = new RoadmapDuplicationService(roadmaps, mongo, drafts, published);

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

        var result = service.duplicate("source-1", new DuplicateRoadmapRequest("Named copy", "PUBLISHED"), "teacher-1");

        assertThat(result.getId()).isEqualTo("copy-1");
        assertThat(result.getName()).isEqualTo("Named copy");
        verify(mongo).insert(argThat((com.techmap.roadmap.entity.RoadmapDraft draft) ->
                "copy-1".equals(draft.getRoadmapId()) && "Named copy".equals(draft.getName())
                        && draft.getBasePublishEventId() == null));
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

        service.duplicate("source-2", new DuplicateRoadmapRequest("Draft copy", "DRAFT"), "teacher-1");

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
                new DuplicateRoadmapRequest("Copy", "PUBLISHED"), "viewer"))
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

        service.duplicate("source-3", new DuplicateRoadmapRequest("Copy", "DRAFT"), "teacher-1");

        verify(mongo).insert(argThat((com.techmap.roadmap.entity.RoadmapDraft draft) -> {
            RoadmapActivityAttachment attachment = draft.getAttachments().get(0);
            return !"activity-old".equals(attachment.getLogicalActivityId())
                    && !"node-3".equals(attachment.getNodeId())
                    && draft.getNodes().stream().anyMatch(node -> node.getNodeId().equals(attachment.getNodeId()))
                    && "quiz-1".equals(attachment.getAssetId());
        }));
    }
}
