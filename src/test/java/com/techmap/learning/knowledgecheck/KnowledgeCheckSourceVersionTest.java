package com.techmap.learning.knowledgecheck;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;
import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.service.NodeContentSourceResolver;
import com.techmap.roadmap.service.impl.RoadmapDraftService;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.roadmap.repository.impl.*;
import com.techmap.roadmap.service.impl.RoadmapDocumentSyncService;
import com.techmap.roadmap.event.RoadmapStreamEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.result.UpdateResult;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.*;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.dao.OptimisticLockingFailureException;

class KnowledgeCheckSourceVersionTest {
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final RoadMapRepository repo = mock(RoadMapRepository.class);
    final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    final NodeContentSourceResolver resolver = new NodeContentSourceResolver(mongo, new RoadmapDraftService(mongo, versions), versions);
    final Actor actor = new Actor("owner", true);
    RoadMap roadmap() {
        var root = RoadMap.builder().ownerId("owner").sourceRevision(2L)
                .nodes(List.of(Node.builder().nodeId("n").content("Draft now").build())).build();
        root.setId("r");
        when(repo.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.of(root));
        when(versions.getCurrent("r")).thenThrow(new com.techmap.shared.exception.AppException(
                com.techmap.shared.exception.ErrorCode.ROADMAP_VERSION_NOT_FOUND));
        return root;
    }
    RoadmapDraft storedDraft() {
        var draft = RoadmapDraft.builder().id("r").name("Draft name").description("Draft description")
                .checkpointSequence(7).nodes(List.of(Node.builder().nodeId("n").content("Draft now").build()))
                .edges(List.of(Edge.builder().edgeId("draft-edge").source("n").target("other").build())).build();
        when(mongo.findById("r", RoadmapDraft.class)).thenReturn(draft);
        return draft;
    }
    @Test void springDataRepositoryDispatchesSaveToRevisionFragmentWithoutDatabase() throws Exception {
        var conversions = org.springframework.data.mongodb.core.convert.MongoCustomConversions.create(adapter -> {});
        var context = new org.springframework.data.mongodb.core.mapping.MongoMappingContext();
        context.setSimpleTypeHolder(conversions.getSimpleTypeHolder()); context.afterPropertiesSet();
        var converter = new org.springframework.data.mongodb.core.convert.MappingMongoConverter(
                org.springframework.data.mongodb.core.convert.NoOpDbRefResolver.INSTANCE, context);
        converter.setCustomConversions(conversions); converter.afterPropertiesSet();
        when(mongo.getConverter()).thenReturn(converter);
        when(mongo.getCollectionName(RoadMap.class)).thenReturn("RoadMap");
        var factory = new org.springframework.data.mongodb.repository.support.MongoRepositoryFactory(mongo);
        var fragments = org.springframework.data.repository.core.support.RepositoryComposition.RepositoryFragments
                .just(new RoadMapRevisionWriterImpl(mongo));
        var repository = factory.getRepository(RoadMapRepository.class, fragments);
        var root = RoadMap.builder().build(); when(mongo.insert(root)).thenReturn(root);
        assertThat(repository.save(root).getSourceRevision()).isZero();
        verify(mongo).insert(root); verify(mongo, never()).save(root);
    }
    @Test void snapshotRoundTripCopiesContentAndResourcesWithoutResolvingDatabaseReferences() throws Exception {
        var conversions = org.springframework.data.mongodb.core.convert.MongoCustomConversions.create(adapter -> {});
        var context = new org.springframework.data.mongodb.core.mapping.MongoMappingContext();
        context.setSimpleTypeHolder(conversions.getSimpleTypeHolder()); context.afterPropertiesSet();
        var converter = new org.springframework.data.mongodb.core.convert.MappingMongoConverter(
                org.springframework.data.mongodb.core.convert.NoOpDbRefResolver.INSTANCE, context);
        converter.setCustomConversions(conversions); converter.afterPropertiesSet();
        var root = roadmap();
        var snapshot = new RoadmapPublishedSource("v", "r", "owner", "Name", "Description", root.getNodes(), root.getEdges(), root.getResources(), 2L, Instant.EPOCH);
        var encoded = new org.bson.Document(); converter.write(snapshot, encoded);
        root.getNodes().getFirst().setContent("Changed Draft");
        var decoded = converter.read(RoadmapPublishedSource.class, encoded);
        assertThat(decoded.nodes().getFirst().getContent()).isEqualTo("Draft now");
        assertThat(decoded.id()).isEqualTo("v");
    }
    @Test void writerAdvancesLegacyAndConflictsInsteadOfOverwritingNewerContent() {
        var writer = new RoadMapRevisionWriterImpl(mongo);
        var root = roadmap(); root.setSourceRevision(null);
        when(mongo.findAndReplace(any(Query.class), same(root), any(FindAndReplaceOptions.class))).thenReturn(root);
        assertThat(writer.save(root).getSourceRevision()).isEqualTo(1L);
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).findAndReplace(query.capture(), same(root), any(FindAndReplaceOptions.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("sourceRevision", null);
        when(mongo.findAndReplace(any(Query.class), same(root), any(FindAndReplaceOptions.class))).thenReturn(null);
        assertThatThrownBy(() -> writer.save(root)).isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(root.getSourceRevision()).isEqualTo(1L);
    }
    @Test void newRoadmapStartsAtZeroWithoutExtraRead() {
        var root = RoadMap.builder().build(); when(mongo.insert(root)).thenReturn(root);
        assertThat(new RoadMapRevisionWriterImpl(mongo).save(root).getSourceRevision()).isZero();
        verify(mongo, never()).findOne(any(Query.class), any(Class.class));
    }
    @Test void revisionChangesOnlyWhenTheSelectedDraftNodeChanges() {
        var root = roadmap();
        var draft = storedDraft();
        var source = new StoredNodeKnowledgeCheckSource(repo, mongo, null, resolver);
        var node = draft.getNodes().getFirst();
        var old = source.current(actor, "r", "n");
        root.setSourceRevision(4L);
        root.setNodes(List.of(Node.builder().nodeId("n").content("Stale root").build()));
        draft.setCheckpointSequence(8);
        draft.setNodes(List.of(node, Node.builder().nodeId("new").content("Other lesson").build()));
        assertThat(source.current(actor, "r", "n")).isEqualTo(old);
        assertThat(source.loadForEditing(actor, source.current(actor, "r", "new")).plainText()).isEqualTo("Other lesson");
        node.setContent("Changed lesson");
        assertThatThrownBy(() -> source.loadForEditing(actor, old)).isInstanceOfSatisfying(DraftException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.SOURCE_CHANGED));
        draft.setNodes(List.of());
        assertThatThrownBy(() -> source.current(actor, "r", "n")).isInstanceOfSatisfying(DraftException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.NOT_FOUND));
    }
    @Test void publishedUsesSnapshotEvenAfterDraftNodeIsDeleted() {
        var root = roadmap(); root.setNodes(List.of());
        var v1 = new RoadmapPublishedSource("v1", "r", "owner", "Name", "Description",
                List.of(Node.builder().nodeId("n").content("Immutable V1").build()), List.of(), List.of(), 1L, Instant.EPOCH);
        when(mongo.findOne(any(Query.class), eq(RoadmapPublishedSource.class))).thenReturn(v1);
        var source = new StoredNodeKnowledgeCheckSource(repo, mongo, null, resolver);
        var ref = source.current(actor, "r", "n", "v1");
        assertThat(source.loadForEditing(actor, ref).plainText()).isEqualTo("Immutable V1");
        assertThat(ref.kind()).isEqualTo(SourceKind.PUBLISHED);
        assertThatThrownBy(() -> source.current(new Actor("other", true), "r", "n", "v1"))
                .isInstanceOfSatisfying(DraftException.class, e -> assertThat(e.reason()).isEqualTo(Reason.FORBIDDEN));
        verify(mongo, never()).save(any(Object.class));
    }
    KnowledgeCheckSourceTransactions transactions(PlatformTransactionManager manager) {
        when(manager.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
        return new KnowledgeCheckSourceTransactions(mongo, new TransactionTemplate(manager));
    }
    @Test void fenceFailureRollsBackAndDoesNotInsertSnapshot() {
        roadmap(); var manager = mock(PlatformTransactionManager.class); var tx = transactions(manager);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(RoadMap.class))).thenReturn(UpdateResult.acknowledged(0L, 0L, null));
        var source = new StoredNodeKnowledgeCheckSource(repo, mongo, tx, resolver);
        assertThatThrownBy(() -> source.publish(actor, source.current(actor, "r", "n")))
                .isInstanceOfSatisfying(DraftException.class, e -> assertThat(e.reason()).isEqualTo(Reason.SOURCE_CHANGED));
        verify(manager).rollback(any()); verify(mongo, never()).insert(any(Object.class));
    }
    @Test void manualPublicationInsertsSeparateVersionAfterFenceAndDoesNotMutateDraft() {
        var root = roadmap();
        root.setNodes(List.of(Node.builder().nodeId("n").content("Old root").build()));
        var savedDraft = storedDraft();
        var manager = mock(PlatformTransactionManager.class); var tx = transactions(manager);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class)))
                .thenReturn(UpdateResult.acknowledged(1L, 1L, null));
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(RoadMap.class))).thenReturn(UpdateResult.acknowledged(1L, 1L, null));
        var source = new StoredNodeKnowledgeCheckSource(repo, mongo, tx, resolver);
        var version = source.publish(actor, source.current(actor, "r", "n"));
        var snapshot = ArgumentCaptor.forClass(RoadmapPublishedSource.class);
        verify(mongo).insert(snapshot.capture()); verify(manager).commit(any());
        assertThat(snapshot.getValue().id()).isEqualTo(version.versionId());
        assertThat(snapshot.getValue().name()).isEqualTo("Draft name");
        assertThat(snapshot.getValue().description()).isEqualTo("Draft description");
        assertThat(snapshot.getValue().draftRevision()).isEqualTo(savedDraft.getCheckpointSequence());
        assertThat(snapshot.getValue().edges()).extracting(Edge::getEdgeId).containsExactly("draft-edge");
        assertThat(snapshot.getValue().nodes().getFirst().getContent()).isEqualTo("Draft now");
        assertThat(root.getSourceRevision()).isEqualTo(2L); verify(repo, never()).save(any());
    }
    @Test void familyConflictRollsBackSourceFenceAsWell() {
        var manager = mock(PlatformTransactionManager.class); var tx = transactions(manager);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(RoadMap.class))).thenReturn(UpdateResult.acknowledged(1L, 1L, null));
        storedDraft();
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class)))
                .thenReturn(UpdateResult.acknowledged(1L, 1L, null));
        var store = mock(DraftStore.class);
        var draft = new KnowledgeCheckDraft("d", "owner", new SourceRef("r", "n", SourceKind.DRAFT, StoredNodeKnowledgeCheckSource.draftRevision("Draft now"), null),
                List.of(), Instant.EPOCH, Instant.EPOCH);
        assertThat(tx.guard(store).insert(draft)).isFalse();
        var status = ArgumentCaptor.forClass(org.springframework.transaction.TransactionStatus.class);
        verify(manager).commit(status.capture());
        assertThat(status.getValue().isRollbackOnly()).isTrue(); // concrete Mongo manager honors this marker
    }
    @Test void changedOrMissingDraftRollsBackWithoutWritingQuestions() {
        roadmap();
        var manager = mock(PlatformTransactionManager.class);
        var tx = transactions(manager);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(RoadMap.class)))
                .thenReturn(UpdateResult.acknowledged(1L, 1L, null));
        var source = new StoredNodeKnowledgeCheckSource(repo, mongo, tx, resolver);
        var work = mock(java.util.function.Supplier.class);
        var seeded = source.current(actor, "r", "n");
        assertSourceChanged(() -> tx.write(actor.userId(), seeded, work));

        var saved = storedDraft();
        saved.getNodes().getFirst().setContent("Editor changed this node during generation");
        assertSourceChanged(() -> tx.write(actor.userId(), seeded, work));

        var fresh = source.current(actor, "r", "n");
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(RoadmapDraft.class)))
                .thenReturn(UpdateResult.acknowledged(0L, 0L, null));
        assertSourceChanged(() -> tx.write(actor.userId(), fresh, work));
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).updateFirst(query.capture(), any(Update.class), eq(RoadmapDraft.class));
        assertThat(query.getValue().getQueryObject().get("nodes", org.bson.Document.class)
                .get("$elemMatch", org.bson.Document.class))
                .containsEntry("nodeId", "n").containsEntry("content", "Editor changed this node during generation");
        verify(manager, times(3)).rollback(any());
        verifyNoInteractions(work);
    }

    @Test void oldRevisionCanBeRegeneratedButCannotBeReadOrDeleted() {
        roadmap();
        storedDraft();
        var source = new StoredNodeKnowledgeCheckSource(repo, mongo, null, resolver);
        var oldRef = new SourceRef("r", "n", SourceKind.DRAFT, "draft-r2:" +
                StoredNodeKnowledgeCheckSource.fingerprint("Draft now"), null);
        var old = new KnowledgeCheckDraft("old", actor.userId(), oldRef, List.of(), Instant.EPOCH, Instant.EPOCH);
        var store = mock(DraftStore.class);
        when(store.find("old")).thenReturn(Optional.of(old));
        when(store.replace(eq(old), any(), any())).thenReturn(true);
        Item card = new Item("card", Type.FLASHCARD, "Front", "Back", "Hint", List.of());
        var service = new KnowledgeCheckDraftService(source, (snapshot, types, difficulty) -> List.of(card), store);
        assertSourceChanged(() -> service.read(actor, "old"));
        assertSourceChanged(() -> service.delete(actor, "old"));
        verify(store, never()).delete(any());
        var fresh = source.current(actor, "r", "n");
        var replacement = service.regenerate(actor, "old", fresh, Set.of(Type.FLASHCARD), Difficulty.EASY,
                Map.of(Type.FLASHCARD, 1));
        assertThat(replacement.source()).isEqualTo(fresh);
        verify(store).replace(eq(old), argThat(retired -> retired.source().equals(oldRef)), eq(replacement));
    }

    private void assertSourceChanged(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(DraftException.class,
                error -> assertThat(error.reason()).isEqualTo(Reason.SOURCE_CHANGED));
    }

    @Test void realtimeOrdersNumericRedisIdsAndAdvancesRevisionInSameUpdate() {
        when(mongo.exists(any(Query.class), eq(RoadMap.class))).thenReturn(true);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(RoadMap.class))).thenReturn(UpdateResult.acknowledged(0L, 0L, null));
        var sync = new RoadmapDocumentSyncService(mongo, new ObjectMapper(), mock(RoadmapCategoryRepository.class));
        assertThat(sync.applySnapshot(RoadmapStreamEvent.builder().roadmapId("r").streamId("100-12").nodes("[]").edges("[]").build())).isTrue();
        var query = ArgumentCaptor.forClass(Query.class); var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(query.capture(), update.capture(), eq(RoadMap.class));
        assertThat(query.getValue().getQueryObject().toJson()).contains("realtimeMillis", "realtimeSequence", "100", "12");
        assertThat(update.getValue().getUpdateObject().get("$inc", org.bson.Document.class)).containsEntry("sourceRevision", 1L);
        assertThatThrownBy(() -> sync.applySnapshot(RoadmapStreamEvent.builder().roadmapId("r").build())).isInstanceOf(IllegalArgumentException.class);
    }
}
