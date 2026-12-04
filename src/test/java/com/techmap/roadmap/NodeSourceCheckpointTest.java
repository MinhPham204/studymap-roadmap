package com.techmap.roadmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.controller.RoadmapNodeChatSourceController;
import com.techmap.roadmap.embedding.EmbeddingSourceOutbox;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapDraftCheckpoint;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.RoadmapPublishedVersion;
import com.techmap.roadmap.service.NodeContentSourceResolver;
import com.techmap.roadmap.service.impl.RoadmapDraftService;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.learning.mylearning.MyLearningAccess;
import org.springframework.data.redis.core.StringRedisTemplate;
import com.techmap.roadmap.event.RoadmapStreamEvent;
import com.techmap.roadmap.event.RoadmapStreamProcessor;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import com.techmap.roadmap.service.impl.RoadmapDocumentSyncService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class NodeSourceCheckpointTest {
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    @Test void editorCheckpointChangesDraftChatBeforePublishedChat() throws Exception {
        var root = RoadMap.builder().ownerId("owner").name("Old roadmap").sourceRevision(0L)
                .nodes(List.of(Node.builder().nodeId("n").label("Old label").content("<p>old lesson</p>").build(),
                        Node.builder().nodeId("p").label("Old neighbour").content("<p>old neighbour text</p>").build()))
                .edges(List.of(Edge.builder().edgeId("e").source("p").target("n").build()))
                .build();
        root.setId("r");
        root.setScope(com.techmap.roadmap.enums.EAccessStatusRoadmap.PUBLIC);
        var draft = RoadmapDraft.empty("r");
        var repo = mock(RoadMapRepository.class);
        when(repo.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.of(root));
        when(repo.findById("r")).thenReturn(Optional.of(root));
        var mongo = mock(MongoTemplate.class);
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(RoadmapDraft.class)))
                .thenAnswer(call -> {
                    var set = ((Update) call.getArgument(1)).getUpdateObject().get("$set", org.bson.Document.class);
                    @SuppressWarnings("unchecked") var nodes = (List<Node>) set.get("nodes");
                    draft.setNodes(nodes);
                    return draft;
                });
        when(mongo.findById("r", RoadmapDraft.class)).thenReturn(draft);
        var outbox = mock(EmbeddingSourceOutbox.class);
        when(outbox.isEnabled()).thenReturn(true);
        var sync = new RoadmapDocumentSyncService(mongo, new ObjectMapper(), mock(RoadmapCategoryRepository.class), outbox);

        var processed = new RoadmapStreamProcessor(sync).processEvent(Map.of(
                "eventType", "DRAFT_CHECKPOINT", "roadmapId", "r", "checkpointId", "r:1", "checkpointSequence", "1",
                "nodes", "[{\"nodeId\":\"n\",\"label\":\"New label\",\"content\":\"<p>new lesson</p>\"},"
                        + "{\"nodeId\":\"p\",\"label\":\"New neighbour\",\"content\":\"<p>new neighbour text</p>\"},"
                        + "{\"nodeId\":\"added\",\"label\":\"Added\",\"content\":\"<p>added lesson</p>\"}]",
                "edges", "[]", "roadmapInfo", "{}"));

        assertThat(processed).isNotNull();
        assertThat(draft.getNodes()).extracting(Node::getLabel).containsExactly("New label", "New neighbour", "Added");
        // No write of any kind targets the current roadmap, and no embedding pointer is staged.
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(RoadMap.class));
        verify(mongo, never()).findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(RoadMap.class));
        verify(repo, never()).save(any());
        verifyNoInteractions(outbox);

        var versions = new RoadmapVersionService(mongo, mock(StringRedisTemplate.class), new ObjectMapper());
        var resolver = new NodeContentSourceResolver(mongo, new RoadmapDraftService(mongo, versions), versions);
        var chat = new RoadmapNodeChatSourceController(repo, mock(MyLearningAccess.class), resolver);
        when(mongo.findOne(any(Query.class), eq(RoadmapPublishedVersion.class)))
                .thenReturn(RoadmapPublishedVersion.builder().roadmapId("r").versionNumber(1)
                        .name(root.getName()).nodes(root.getNodes()).edges(root.getEdges()).build());

        login("owner");
        assertThat(chat.source("r", "n").getResult().plainText()).isEqualTo("new lesson");
        assertThat(chat.source("r", "added").getResult().nodeLabel()).isEqualTo("Added");
        login("learner");
        assertThat(chat.source("r", "n").getResult().plainText()).isEqualTo("old lesson");

        when(mongo.findById("r:publish", RoadmapDraftCheckpoint.class)).thenReturn(
                RoadmapDraftCheckpoint.builder().roadmapId("r").checkpointId("r:1")
                        .checkpointSequence(1).name("Updated roadmap")
                        .nodes(draft.getNodes()).edges(List.of()).build());
        var published = new java.util.concurrent.atomic.AtomicReference<RoadmapPublishedCurrent>();
        when(mongo.findById("r", RoadmapPublishedCurrent.class)).thenAnswer(call -> published.get());
        when(mongo.insert(any(RoadmapPublishedCurrent.class))).thenAnswer(call -> {
            RoadmapPublishedCurrent snapshot = call.getArgument(0);
            published.set(snapshot);
            return snapshot;
        });
        versions.publishCurrent("r", "publish", "owner");

        var updated = chat.source("r", "n").getResult();
        assertThat(updated.plainText()).isEqualTo("new lesson");
        assertThat(updated.revision()).startsWith("published-content:");
        assertThat(updated.roadmapName()).isEqualTo("Updated roadmap");
        assertThat(chat.source("r", "added").getResult().nodeLabel()).isEqualTo("Added");
    }

    private void login(String userId) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(userId, "x", List.of()));
    }
}
