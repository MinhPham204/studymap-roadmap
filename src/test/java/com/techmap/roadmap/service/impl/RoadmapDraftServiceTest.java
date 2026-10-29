package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.config.aop.context.RoadmapContext;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.dto.response.roadmap.RoadmapVersionResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RoadmapDraftServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    private final RoadmapDraftService service = new RoadmapDraftService(mongo, versions);

    @AfterEach
    void clearContext() {
        RoadmapContext.clear();
    }

    @Test
    void initializesDraftFromLegacyRoadmapWithoutMutatingSource() {
        RoadMap source = RoadMap.builder().name("Java").description("Basics")
                .nodes(List.of(Node.builder().nodeId("n1").label("Intro").build()))
                .edges(List.of(Edge.builder().edgeId("e1").source("n1").target("n2").build()))
                .build();
        source.setId("roadmap-1");
        RoadmapContext.setRoadmap(source);
        when(versions.getLatest("roadmap-1")).thenThrow(new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND));
        when(mongo.findById("roadmap-1", RoadmapDraft.class)).thenReturn(null);

        var response = service.getOrInitialize("roadmap-1");

        assertThat(response.getNodes()).hasSize(1);
        assertThat(response.getEdges()).hasSize(1);
        assertThat(response.getCheckpointSequence()).isZero();
        assertThat(response.getBaseRoadmapVersionId()).isNull();
        verify(mongo).insert(argThat((RoadmapDraft draft) ->
                draft.getId().equals("roadmap-1") && draft.getNodes().size() == 1));
        assertThat(source.getNodes()).hasSize(1);
        assertThat(source.getName()).isEqualTo("Java");
    }

    @Test
    void initializesDraftFromLatestPublishedSnapshotAndRecordsBaseline() {
        RoadMap source = RoadMap.builder().name("Legacy").build();
        source.setId("roadmap-published");
        RoadmapContext.setRoadmap(source);
        when(mongo.findById("roadmap-published", RoadmapDraft.class)).thenReturn(null);
        when(versions.getLatest("roadmap-published")).thenReturn(RoadmapVersionResponse.builder()
                .roadmapId("roadmap-published").roadmapVersionId("v2").versionNumber(2)
                .name("Published title").description("Published description")
                .nodes(List.of(Node.builder().nodeId("published-node").build())).edges(List.of()).build());

        var response = service.getOrInitialize("roadmap-published");

        assertThat(response.getName()).isEqualTo("Published title");
        assertThat(response.getBaseRoadmapVersionId()).isEqualTo("v2");
        verify(mongo).insert(argThat((RoadmapDraft draft) -> "v2".equals(draft.getBaseRoadmapVersionId())
                && "published-node".equals(draft.getNodes().get(0).getNodeId())));
    }

    @Test
    void readsExistingDraftWithoutReseedingIt() {
        RoadMap source = RoadMap.builder().name("Legacy title").build();
        source.setId("roadmap-2");
        RoadmapContext.setRoadmap(source);
        RoadmapDraft draft = RoadmapDraft.empty("roadmap-2");
        draft.setBaseRoadmapVersionId(null);
        draft.setName("Draft title");
        draft.setCheckpointSequence(4);
        when(mongo.findById("roadmap-2", RoadmapDraft.class)).thenReturn(draft);

        var response = service.getOrInitialize("roadmap-2");

        assertThat(response.getName()).isEqualTo("Draft title");
        assertThat(response.getCheckpointSequence()).isEqualTo(4);
        assertThat(response.getBaseRoadmapVersionId()).isNull();
        verify(mongo, never()).insert(any(RoadmapDraft.class));
    }
}
