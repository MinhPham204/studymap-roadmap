package com.techmap.learning.knowledgecheck;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoClients;
import com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.SourceKind;
import com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.SourceRef;
import com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.DraftException;
import com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.Reason;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.event.RoadmapStreamEvent;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import com.techmap.roadmap.service.impl.RoadmapDocumentSyncService;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "KNOWLEDGE_CHECK_TEST_REPLICA_SET_URI", matches = ".+")
class KnowledgeCheckDraftFenceIntegrationTest {
    @Test void checkpointBetweenDraftReadAndFenceAbortsTheQuestionWrite() throws Exception {
        String database = "knowledge_check_fence_" + UUID.randomUUID().toString().replace("-", "");
        try (var client = MongoClients.create(System.getenv("KNOWLEDGE_CHECK_TEST_REPLICA_SET_URI"));
                var editor = Executors.newSingleThreadExecutor()) {
            var factory = new SimpleMongoClientDatabaseFactory(client, database);
            var mongo = new MongoTemplate(factory);
            try {
                var root = RoadMap.builder().ownerId("owner").build();
                root.setId("roadmap");
                mongo.insert(root);
                var draft = RoadmapDraft.empty("roadmap");
                draft.setNodes(List.of(Node.builder().nodeId("n").content("before").build()));
                mongo.insert(draft);

                var sync = new RoadmapDocumentSyncService(mongo, new ObjectMapper(), mock(RoadmapCategoryRepository.class));
                var checkpoint = RoadmapStreamEvent.builder().roadmapId("roadmap").checkpointId("cp-1")
                        .checkpointSequence("1").nodes("[{\"nodeId\":\"n\",\"content\":\"after\"}]").edges("[]").build();
                var fencedMongo = spy(mongo);
                doAnswer(call -> {
                    var before = (RoadmapDraft) call.callRealMethod();
                    assertThat(editor.submit(() -> sync.applyDraftSnapshot(checkpoint)).get(10, TimeUnit.SECONDS)).isTrue();
                    return before;
                }).when(fencedMongo).findById("roadmap", RoadmapDraft.class);

                var transactions = new KnowledgeCheckSourceTransactions(fencedMongo, factory);
                var ref = new SourceRef("roadmap", "n", SourceKind.DRAFT,
                        StoredNodeKnowledgeCheckSource.draftRevision("before"), null);
                var write = mock(java.util.function.Supplier.class);
                assertThatThrownBy(() -> transactions.write("owner", ref, write))
                        .isInstanceOfSatisfying(DraftException.class,
                                error -> assertThat(error.reason()).isEqualTo(Reason.SOURCE_CHANGED));
                verifyNoInteractions(write);
                assertThat(mongo.findById("roadmap", RoadmapDraft.class).getNodes().getFirst().getContent()).isEqualTo("after");
            } finally {
                client.getDatabase(database).drop();
            }
        }
    }
}
