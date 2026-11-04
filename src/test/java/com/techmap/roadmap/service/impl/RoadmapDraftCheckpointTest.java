package com.techmap.roadmap.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapDraftCheckpoint;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.event.RoadmapStreamEvent;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import java.util.List;

class RoadmapDraftCheckpointTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final RoadmapDocumentSyncService sync = new RoadmapDocumentSyncService(
            mongo, new ObjectMapper(), mock(RoadmapCategoryRepository.class));

    @Test
    void duplicateCheckpointDoesNotOverwriteCurrentDraft() {
        RoadmapDraft persisted = RoadmapDraft.empty("r1");
        persisted.setCheckpointSequence(3);
        persisted.setCheckpointId("r1:3");
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(RoadmapDraft.class))).thenReturn(null);
        when(mongo.findById("r1", RoadmapDraft.class)).thenReturn(persisted);

        boolean acceptedAsDurable = sync.applyDraftSnapshot(event("r1", "r1:3", "3"));

        assertThat(acceptedAsDurable).isTrue();
        assertThat(persisted.getCheckpointSequence()).isEqualTo(3);
        verify(mongo, never()).save(any(RoadmapDraft.class));
    }

    @Test
    void olderCheckpointIsIgnoredWhenNewerCheckpointAlreadyExists() {
        RoadmapDraft persisted = RoadmapDraft.empty("r1");
        persisted.setCheckpointSequence(8);
        persisted.setCheckpointId("r1:8");
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(RoadmapDraft.class))).thenReturn(null);
        when(mongo.findById("r1", RoadmapDraft.class)).thenReturn(persisted);

        assertThat(sync.applyDraftSnapshot(event("r1", "r1:7", "7"))).isTrue();
        assertThat(persisted.getCheckpointSequence()).isEqualTo(8);
        assertThat(persisted.getCheckpointId()).isEqualTo("r1:8");
    }

    @Test
    void publishCheckpointStagesImmutableSnapshotEvenWhenDraftHasAdvanced() {
        RoadmapDraft updated = RoadmapDraft.empty("r1");
        updated.setCheckpointSequence(10);
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(RoadmapDraft.class))).thenReturn(updated);
        when(mongo.exists(any(Query.class), eq(RoadmapDraftCheckpoint.class))).thenReturn(false);

        RoadmapStreamEvent event = RoadmapStreamEvent.builder()
                .eventType("DRAFT_CHECKPOINT")
                .roadmapId("r1")
                .checkpointId("r1:9")
                .checkpointSequence("9")
                .nodes("[]")
                .edges("[]")
                .roadmapInfo("{}")
                .publishRequestId("publish-1")
                .stateVector("state-at-9")
                .build();
        sync.applyDraftSnapshot(event);

        verify(mongo).insert(argThat((RoadmapDraftCheckpoint staged) ->
                "r1:9".equals(staged.getCheckpointId())
                        && staged.getCheckpointSequence() == 9
                        && "state-at-9".equals(staged.getStateVector())));
    }

    @Test
    void checkpointPreservesNodeResourceMetadataInStagedPublishSnapshot() {
        RoadmapDraft updated = RoadmapDraft.empty("r1");
        ResourceNode resource = ResourceNode.builder().resourceId("resource-1").fileId("file-1")
                .title("Notes").url("/file/file-1/access").kind("PDF").purpose("LESSON")
                .required(true).order(0).build();
        String nodes = "[{\"nodeId\":\"n1\",\"label\":\"One\",\"resources\":["
                + "{\"resourceId\":\"resource-1\",\"fileId\":\"file-1\",\"title\":\"Notes\","
                + "\"url\":\"/file/file-1/access\",\"kind\":\"PDF\",\"purpose\":\"LESSON\","
                + "\"required\":true,\"order\":0}]}]";
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class),
                eq(RoadmapDraft.class))).thenReturn(updated);
        when(mongo.exists(any(Query.class), eq(RoadmapDraftCheckpoint.class))).thenReturn(false);

        RoadmapStreamEvent event = RoadmapStreamEvent.builder().eventType("DRAFT_CHECKPOINT")
                .roadmapId("r1").checkpointId("r1:12").checkpointSequence("12")
                .nodes(nodes).edges("[]").roadmapInfo("{}").publishRequestId("publish-resource").build();
        sync.applyDraftSnapshot(event);

        verify(mongo).insert(argThat((RoadmapDraftCheckpoint checkpoint) ->
                checkpoint.getNodes().get(0).getResources().get(0).getResourceId().equals(resource.getResourceId())
                        && checkpoint.getNodes().get(0).getResources().get(0).getFileId().equals("file-1")
                        && checkpoint.getNodes().get(0).getResources().get(0).getRequired()
                        && checkpoint.getNodes().get(0).getResources().get(0).getOrder() == 0));
    }

    private RoadmapStreamEvent event(String roadmapId, String checkpointId, String sequence) {
        return RoadmapStreamEvent.builder()
                .eventType("DRAFT_CHECKPOINT")
                .roadmapId(roadmapId)
                .checkpointId(checkpointId)
                .checkpointSequence(sequence)
                .nodes("[]")
                .edges("[]")
                .roadmapInfo("{}")
                .build();
    }
}
