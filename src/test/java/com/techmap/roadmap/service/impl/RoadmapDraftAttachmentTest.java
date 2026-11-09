package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.config.aop.context.RoadmapContext;
import com.techmap.roadmap.dto.request.roadmap.AttachRoadmapActivityRequest;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.learning.entity.Quiz;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import com.mongodb.client.result.UpdateResult;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RoadmapDraftAttachmentTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    private final RoadmapDraftService service = new RoadmapDraftService(mongo, versions);

    @AfterEach void clearContext() { RoadmapContext.clear(); }

    @Test
    void attachesOnlyTeacherOwnedAssetToNodeInDraft() {
        RoadMap roadmap = RoadMap.builder().ownerId("teacher-1").name("Map").build();
        roadmap.setId("roadmap-1");
        RoadmapContext.setRoadmap(roadmap);
        RoadmapDraft draft = RoadmapDraft.builder().id("roadmap-1").roadmapId("roadmap-1")
                .checkpointId("cp-1").nodes(List.of(Node.builder().nodeId("node-1").build()))
                .attachments(List.of()).build();
        Quiz quiz = Quiz.builder().teacherId("teacher-1").build();
        when(mongo.findById("roadmap-1", RoadmapDraft.class)).thenReturn(draft);
        when(mongo.findById("quiz-1", Quiz.class)).thenReturn(quiz);
        UpdateResult updateResult = mock(UpdateResult.class);
        when(updateResult.getModifiedCount()).thenReturn(1L);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class))).thenReturn(updateResult);
        when(versions.getLatest("roadmap-1")).thenThrow(new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND));

        var response = service.attachActivity("roadmap-1", new AttachRoadmapActivityRequest(
                RoadmapActivityAttachment.Scope.NODE, "node-1", RoadmapActivityAttachment.AssetType.QUIZ,
                "quiz-1", 0), "teacher-1");

        assertThat(response.getAttachments()).hasSize(1);
        assertThat(response.getAttachments().get(0).getLogicalActivityId()).isNotBlank();
        assertThat(response.getAttachments().get(0).getAssetId()).isEqualTo("quiz-1");
        assertThat(response.getAttachments().get(0).getLogicalActivityId()).isNotEqualTo("legacy-logical-id");
        assertThat(response.getAttachments().get(0).getNodeId()).isEqualTo("node-1");
        verify(mongo).updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class));
    }

    @Test
    void rejectsNodeOutsideDraftBeforeWritingAttachment() {
        RoadMap roadmap = RoadMap.builder().ownerId("teacher-1").name("Map").build();
        roadmap.setId("roadmap-1");
        RoadmapContext.setRoadmap(roadmap);
        when(mongo.findById("roadmap-1", RoadmapDraft.class)).thenReturn(RoadmapDraft.builder()
                .id("roadmap-1").roadmapId("roadmap-1").nodes(List.of(Node.builder().nodeId("node-1").build()))
                .attachments(List.of()).build());

        assertThatThrownBy(() -> service.attachActivity("roadmap-1", new AttachRoadmapActivityRequest(
                RoadmapActivityAttachment.Scope.NODE, "deleted-node", RoadmapActivityAttachment.AssetType.QUIZ,
                "quiz-1", 0), "teacher-1")).isInstanceOf(AppException.class);
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class));
    }

    @Test
    void attachesRoadmapScopedAssignmentWithoutNode() {
        RoadMap roadmap = RoadMap.builder().ownerId("teacher-1").name("Map").build();
        roadmap.setId("roadmap-1");
        RoadmapContext.setRoadmap(roadmap);
        when(mongo.findById("roadmap-1", RoadmapDraft.class)).thenReturn(RoadmapDraft.builder()
                .id("roadmap-1").roadmapId("roadmap-1").checkpointId("cp-1").nodes(List.of())
                .attachments(List.of()).build());
        when(mongo.findById("assignment-1", com.techmap.learning.entity.Assignment.class))
                .thenReturn(com.techmap.learning.entity.Assignment.builder().teacherId("teacher-1").build());
        UpdateResult updateResult = mock(UpdateResult.class);
        when(updateResult.getModifiedCount()).thenReturn(1L);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class))).thenReturn(updateResult);
        when(versions.getLatest("roadmap-1")).thenThrow(new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND));

        var response = service.attachActivity("roadmap-1", new AttachRoadmapActivityRequest(
                RoadmapActivityAttachment.Scope.ROADMAP, null, RoadmapActivityAttachment.AssetType.ASSIGNMENT,
                "assignment-1", 0), "teacher-1");

        assertThat(response.getAttachments()).singleElement().satisfies(item -> {
            assertThat(item.getScope()).isEqualTo(RoadmapActivityAttachment.Scope.ROADMAP);
            assertThat(item.getNodeId()).isNull();
        });
        verify(mongo).updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class));
    }

    @Test
    void rejectsAssignmentAttachedToNode() {
        RoadMap roadmap = RoadMap.builder().ownerId("teacher-1").name("Map").build();
        roadmap.setId("roadmap-1");
        RoadmapContext.setRoadmap(roadmap);
        assertThatThrownBy(() -> service.attachActivity("roadmap-1", new AttachRoadmapActivityRequest(
                RoadmapActivityAttachment.Scope.NODE, "node-1", RoadmapActivityAttachment.AssetType.ASSIGNMENT,
                "assignment-1", 0), "teacher-1")).isInstanceOf(AppException.class);
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class));
    }

    @Test
    void replacesDraftAssetUsingExpectedStateAndKeepsLogicalActivityIdentity() {
        RoadMap roadmap = RoadMap.builder().ownerId("teacher-1").name("Map").build();
        roadmap.setId("roadmap-1");
        RoadmapContext.setRoadmap(roadmap);
        var original = RoadmapActivityAttachment.builder().logicalActivityId("logical-1")
                .scope(RoadmapActivityAttachment.Scope.ROADMAP).assetType(RoadmapActivityAttachment.AssetType.QUIZ)
                .assetId("quiz-old").position(2).build();
        RoadmapDraft draft = RoadmapDraft.builder().id("roadmap-1").roadmapId("roadmap-1")
                .checkpointId("cp-1").nodes(List.of()).attachments(List.of(original)).build();
        when(mongo.findById("roadmap-1", RoadmapDraft.class)).thenReturn(draft);
        when(mongo.findById("quiz-new", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        UpdateResult updateResult = mock(UpdateResult.class);
        when(updateResult.getModifiedCount()).thenReturn(1L);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class))).thenReturn(updateResult);

        var response = service.replaceActivity("roadmap-1", "logical-1", new com.techmap.roadmap.dto.request.roadmap.ReplaceDraftActivityRequest(
                "quiz-old", RoadmapActivityAttachment.AssetType.QUIZ, "quiz-new", "cp-1", 0), "teacher-1");

        assertThat(response.getAttachments()).singleElement().satisfies(item -> {
            assertThat(item.getLogicalActivityId()).isEqualTo("logical-1");
            assertThat(item.getAssetId()).isEqualTo("quiz-new");
            assertThat(item.getPosition()).isEqualTo(2);
        });
        verify(mongo).updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class));
    }

    @Test
    void rejectsDraftReplacementWhenExpectedAssetIsStale() {
        RoadMap roadmap = RoadMap.builder().ownerId("teacher-1").name("Map").build();
        roadmap.setId("roadmap-1");
        RoadmapContext.setRoadmap(roadmap);
        var current = RoadmapActivityAttachment.builder().logicalActivityId("logical-1")
                .scope(RoadmapActivityAttachment.Scope.ROADMAP).assetType(RoadmapActivityAttachment.AssetType.QUIZ)
                .assetId("quiz-current").position(0).build();
        when(mongo.findById("roadmap-1", RoadmapDraft.class)).thenReturn(RoadmapDraft.builder()
                .id("roadmap-1").roadmapId("roadmap-1").checkpointId("cp-1").attachments(List.of(current)).build());
        assertThatThrownBy(() -> service.replaceActivity("roadmap-1", "logical-1",
                new com.techmap.roadmap.dto.request.roadmap.ReplaceDraftActivityRequest("quiz-old",
                        RoadmapActivityAttachment.AssetType.QUIZ, "quiz-new", "cp-1", 0), "teacher-1"))
                .isInstanceOf(AppException.class);
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class));
    }
}
