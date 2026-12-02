package com.techmap.learning.knowledgecheck;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckPublicationService.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.http.MediaType;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.service.NodeContentSourceResolver;

class KnowledgeCheckPublicationTest {
    final Actor actor = new Actor("teacher", true);
    final SourceRef source = new SourceRef("r", "n", SourceKind.DRAFT, "draft-r1:hash", null);
    final KnowledgeCheckDraft draft = new KnowledgeCheckDraft("draft", actor.userId(), source, List.of(
            new Item("q", Type.MULTIPLE_CHOICE, "Q", "a", "Why", List.of(new Option("a", "Yes", true), new Option("b", "No", false))),
            new Item("sa", Type.SHORT_ANSWER, "SA", "JAVA", "Why", List.of()),
            new Item("card", Type.FLASHCARD, "Front", "Back", "Hint", List.of())), Instant.EPOCH, Instant.EPOCH);
    final DraftStore store = mock(DraftStore.class);
    final RoadMapRepository sourceRepository = mock(RoadMapRepository.class);
    final NodeContentSourceResolver resolver = mock(NodeContentSourceResolver.class);
    final StoredNodeKnowledgeCheckSource sources = new StoredNodeKnowledgeCheckSource(sourceRepository, null, null, resolver);
    final SourcePort sourcePort = mock(SourcePort.class);
    final KnowledgeCheckDraftService drafts = new KnowledgeCheckDraftService(sourcePort, mock(GenerationPort.class), store);
    final KnowledgeCheckSourceTransactions tx = mock(KnowledgeCheckSourceTransactions.class);
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final Map<String, Object> storage = new HashMap<>();
    final List<Object> inserted = new ArrayList<>();
    final Settings settings = new Settings("Java test", 20, 2, true, false);
    final KnowledgeCheckPublicationService service = new KnowledgeCheckPublicationService(drafts, sources, tx, mongo);
    KnowledgeCheckPublicationTest() {
        when(sourceRepository.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.of(RoadMap.builder().ownerId(actor.userId()).nodes(List.of(com.techmap.roadmap.entity.Node.builder().nodeId("n").content("Lesson").build())).build()));
        when(resolver.draft(any(RoadMap.class))).thenAnswer(call ->
                RoadmapDraft.builder().nodes(((RoadMap) call.getArgument(0)).getNodes()).build());
        when(store.find(draft.id())).thenReturn(Optional.of(draft));
        when(sourcePort.loadForEditing(actor, source)).thenReturn(new SourceSnapshot(source, "Lesson", actor.userId()));
        when(tx.write(anyString(), any(), any())).thenAnswer(i -> ((Supplier<?>) i.getArgument(2)).get());
        when(mongo.findById(anyString(), any(Class.class))).thenAnswer(i -> storage.get(i.getArgument(1).toString() + i.getArgument(0)));
        when(mongo.insert(any(Object.class))).thenAnswer(i -> {
            Object value = i.getArgument(0); inserted.add(value);
            if (value instanceof Approval a) storage.put(Approval.class.toString() + a.id(), a);
            if (value instanceof Publication p) storage.put(Publication.class.toString() + p.id(), p);
            return value;
        });
    }
    @Test void approvePublishMixedIsImmutableAndIdempotentWithRemappedIds() {
        var approval = service.approve(actor, "draft", 0);
        assertThat(inserted).hasSize(1).allMatch(Approval.class::isInstance);
        var result = service.publish(actor, "draft", 0, settings);
        assertThat(result.snapshot()).isEqualTo(draft);
        assertThat(result.reviewedAt()).isEqualTo(approval.reviewedAt());
        var quiz = inserted.stream().filter(Quiz.class::isInstance).map(Quiz.class::cast).findFirst().orElseThrow();
        var cards = inserted.stream().filter(FlashcardSet.class::isInstance).map(FlashcardSet.class::cast).findFirst().orElseThrow();
        assertThat(quiz.getVisible()).isTrue(); assertThat(cards.getVisible()).isTrue();
        assertThat(quiz.getKnowledgeCheckPublicationId()).isEqualTo(result.id());
        assertThat(quiz.getQuestions()).hasSize(2);
        assertThat(quiz.getQuestions().getFirst().getId()).isNotEqualTo("q");
        assertThat(quiz.getQuestions().getFirst().getCorrectAnswer()).isEqualTo(quiz.getQuestions().getFirst().getOptions().getFirst().getId());
        assertThat(cards.getCards().getFirst().getId()).isNotEqualTo("card");
        assertThat(inserted.stream().filter(Question.class::isInstance)).hasSize(2);
        int count = inserted.size();
        assertThat(service.publish(actor, "draft", 0, settings)).isEqualTo(result);
        assertThat(inserted).hasSize(count);
        assertThatThrownBy(() -> service.publish(actor, "draft", 0, new Settings("Other", 20, 2, true, false))).isInstanceOf(DraftException.class);
        assertThat(draft.items().getFirst().id()).isEqualTo("q");
    }
    @Test void unapprovedStaleAndEmptyCannotCreateLearnerArtifacts() {
        assertThatThrownBy(() -> service.publish(actor, "draft", 0, settings)).isInstanceOfSatisfying(DraftException.class, e -> assertThat(e.reason()).isEqualTo(Reason.APPROVAL_REQUIRED));
        assertThatThrownBy(() -> service.approve(actor, "draft", 1)).isInstanceOf(DraftException.class);
        when(store.find("draft")).thenReturn(Optional.of(new KnowledgeCheckDraft("draft", actor.userId(), source, List.of(), Instant.EPOCH, Instant.EPOCH)));
        assertThatThrownBy(() -> service.approve(actor, "draft", 0)).isInstanceOf(DraftException.class);
        assertThat(inserted).isEmpty();
    }
    @Test void changedDraftInvalidatesApprovalAndFailuresDoNotReturnReceipt() {
        service.approve(actor, "draft", 0);
        when(store.find("draft")).thenReturn(Optional.of(new KnowledgeCheckDraft("draft", actor.userId(), source, draft.items(), Instant.EPOCH, Instant.now(), 1, Status.ACTIVE, null)));
        assertThatThrownBy(() -> service.publish(actor, "draft", 0, settings)).isInstanceOf(DraftException.class);
        assertThat(inserted).hasSize(1);
        when(store.find("draft")).thenReturn(Optional.of(draft));
        when(mongo.insert(any(FlashcardSet.class))).thenThrow(new IllegalStateException("simulated write failure"));
        assertThatThrownBy(() -> service.publish(actor, "draft", 0, settings)).isInstanceOf(IllegalStateException.class);
        assertThat(inserted).noneMatch(Publication.class::isInstance);
        verify(tx, atLeast(2)).write(eq(actor.userId()), eq(source), any());
    }
    @Test void receiptRetrySurvivesDraftDeletionButNotForeignOwner() {
        service.approve(actor, "draft", 0); var result = service.publish(actor, "draft", 0, settings);
        when(store.find("draft")).thenReturn(Optional.empty());
        assertThat(service.publish(actor, "draft", 0, settings)).isEqualTo(result);
        assertThatThrownBy(() -> service.publish(new Actor("other", true), "draft", 0, settings)).isInstanceOf(DraftException.class);
    }
    @Test void learnerRoadmapPermissionRequiredForNewAiQuizButLegacyUnchanged() {
        var roadmaps = mock(RoadMapRepository.class); var access = new AiPublicationAccess(roadmaps);
        Quiz quiz = Quiz.builder().roadmapId("r").knowledgeCheckPublicationId("pub").build();
        var roadmap = RoadMap.builder().ownerId("teacher").permissions(List.of(RoadMapAccessPermission.builder().userId("student").permission(ERoadMapPermission.VIEW).build())).build();
        when(roadmaps.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.of(roadmap));
        access.check(quiz, "student");
        assertThatThrownBy(() -> access.check(quiz, "outsider")).isInstanceOf(com.techmap.learning.exception.AppException.class);
        quiz.setKnowledgeCheckPublicationId(null); access.check(quiz, "outsider");
    }
    @Test void learnerHttpRequestNeverCallsPublicationService() throws Exception {
        var boundary = mock(KnowledgeCheckPublicationService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new KnowledgeCheckPublicationController(boundary)).build();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("student", "test", List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_STUDENT"))));
        try {
            mvc.perform(post("/api/v1/knowledge-check/drafts/d/approve").contentType(MediaType.APPLICATION_JSON).content("{\"editRevision\":0}")).andExpect(status().isForbidden());
            mvc.perform(post("/api/v1/knowledge-check/drafts/d/publish").contentType(MediaType.APPLICATION_JSON).content("{\"editRevision\":0}")).andExpect(status().isForbidden());
            mvc.perform(get("/api/v1/knowledge-check/publications").param("roadmapId", "r").param("nodeId", "n")).andExpect(status().isForbidden());
            verifyNoInteractions(boundary);
        } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
    }
    @Test void reviewRechecksRevisionInsideTransactionAndRequiresPublicationDefaults() {
        var edited = new KnowledgeCheckDraft("draft", actor.userId(), source, draft.items(), Instant.EPOCH, Instant.now(), 1, Status.ACTIVE, null);
        when(store.find("draft")).thenReturn(Optional.of(draft), Optional.of(edited));
        assertThatThrownBy(() -> service.approve(actor, "draft", 0)).isInstanceOf(DraftException.class);
        assertThat(inserted).isEmpty();
        when(store.find("draft")).thenReturn(Optional.of(draft));
        assertThatThrownBy(() -> service.publish(actor, "draft", 0, new Settings("Java", 20, 1, null, false)))
                .isInstanceOf(DraftException.class);
        assertThat(inserted).isEmpty();
    }
    @Test void publishedListKeepsOlderSourceVersionsAndChecksCurrentOwner() {
        service.approve(actor, "draft", 0); var receipt = service.publish(actor, "draft", 0, settings);
        when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(Publication.class))).thenReturn(List.of(receipt));
        assertThat(service.list(actor, "r", "n")).containsExactly(receipt);
        var query = org.mockito.ArgumentCaptor.forClass(org.springframework.data.mongodb.core.query.Query.class);
        verify(mongo).find(query.capture(), eq(Publication.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("ownerId", actor.userId()).doesNotContainKey("source.revision");
        assertThatThrownBy(() -> service.list(new Actor("other", true), "r", "n")).isInstanceOf(DraftException.class);
    }

    // ---- publications list: optional Published-version filter (change harden-assessment-publish-lifecycle, 2.1) ----
    private KnowledgeCheckPublicationService versionedService() {
        var v1 = new com.techmap.learning.knowledgecheck.RoadmapPublishedSource("v1", "r", actor.userId(), "Name", "Description",
                List.of(com.techmap.roadmap.entity.Node.builder().nodeId("n").content("Immutable V1").build()),
                List.of(), List.of(), 1L, Instant.EPOCH);
        when(mongo.findOne(any(org.springframework.data.mongodb.core.query.Query.class), eq(RoadmapPublishedSource.class)))
                .thenReturn(v1);
        return new KnowledgeCheckPublicationService(drafts, new StoredNodeKnowledgeCheckSource(sourceRepository, mongo, tx, resolver), tx, mongo);
    }
    private org.bson.Document listQuery() {
        var query = org.mockito.ArgumentCaptor.forClass(org.springframework.data.mongodb.core.query.Query.class);
        verify(mongo).find(query.capture(), eq(Publication.class));
        return query.getValue().getQueryObject();
    }
    @Test void versionFilterAddsExactSourceVersionCriterionAndKeepsOwnerScope() {
        var versioned = versionedService();
        service.approve(actor, "draft", 0); var receipt = service.publish(actor, "draft", 0, settings);
        when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(Publication.class))).thenReturn(List.of(receipt));
        assertThat(versioned.list(actor, "r", "n", "v1")).containsExactly(receipt);
        assertThat(listQuery()).containsEntry("source.versionId", "v1").containsEntry("ownerId", actor.userId())
                .containsEntry("source.roadmapId", "r").containsEntry("source.nodeId", "n");
    }
    @Test void withoutVersionFilterTheQueryIsUnchanged() {
        for (String none : new String[] {null, "", "  "}) {
            org.mockito.Mockito.clearInvocations(mongo);
            when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(Publication.class))).thenReturn(List.of());
            service.list(actor, "r", "n", none);
            assertThat(listQuery()).doesNotContainKey("source.versionId").containsEntry("ownerId", actor.userId());
        }
    }
    @Test void versionWithoutPublicationsReturnsEmptyListNotAnotherVersionsItems() {
        var versioned = versionedService();
        when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(Publication.class))).thenReturn(List.of());
        assertThat(versioned.list(actor, "r", "n", "v1")).isEmpty();
        assertThat(listQuery()).containsEntry("source.versionId", "v1");
    }
    @Test void draftSourcedPublicationCarriesNoVersionIdSoNeverMatchesAVersionFilter() {
        service.approve(actor, "draft", 0);
        var receipt = service.publish(actor, "draft", 0, settings);
        assertThat(receipt.source().kind()).isEqualTo(SourceKind.DRAFT);
        assertThat(receipt.source().versionId()).isNull();
    }
    @Test void unknownVersionOrNodeNotInVersionFailsNotFoundWithoutQueryingPublications() {
        var versioned = versionedService();
        assertThatThrownBy(() -> versioned.list(actor, "r", "missing-node", "v1")).isInstanceOfSatisfying(DraftException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.NOT_FOUND));
        when(mongo.findOne(any(org.springframework.data.mongodb.core.query.Query.class), eq(RoadmapPublishedSource.class))).thenReturn(null);
        assertThatThrownBy(() -> versioned.list(actor, "r", "n", "ghost")).isInstanceOfSatisfying(DraftException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.NOT_FOUND));
        verify(mongo, never()).find(any(org.springframework.data.mongodb.core.query.Query.class), eq(Publication.class));
    }
    @Test void versionFilterStillRequiresTheRoadmapOwner() {
        var versioned = versionedService();
        assertThatThrownBy(() -> versioned.list(new Actor("other", true), "r", "n", "v1")).isInstanceOfSatisfying(DraftException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.FORBIDDEN));
        verify(mongo, never()).find(any(org.springframework.data.mongodb.core.query.Query.class), eq(Publication.class));
    }
    // ---- publications list: access and immutability (2.2) ----
    @Test void listOfAnotherTeachersOrMissingRoadmapIsRejectedAndReturnsNothing() {
        when(sourceRepository.findByIdAndIsDeletedFalse("foreign")).thenReturn(Optional.of(
                RoadMap.builder().ownerId("someone-else").nodes(List.of()).build()));
        for (String version : new String[] {null, "v1"}) {
            assertThatThrownBy(() -> versionedService().list(actor, "foreign", "n", version)).isInstanceOfSatisfying(DraftException.class,
                    e -> assertThat(e.reason()).isEqualTo(Reason.FORBIDDEN));
            assertThatThrownBy(() -> versionedService().list(actor, "no-such-roadmap", "n", version)).isInstanceOfSatisfying(DraftException.class,
                    e -> assertThat(e.reason()).isEqualTo(Reason.NOT_FOUND));
        }
        verify(mongo, never()).find(any(org.springframework.data.mongodb.core.query.Query.class), eq(Publication.class));
    }
    @Test void nonTeacherActorCannotListEvenWithDirectIds() {
        assertThatThrownBy(() -> service.list(new Actor("student", false), "r", "n", null)).isInstanceOfSatisfying(DraftException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.FORBIDDEN));
        verify(mongo, never()).find(any(org.springframework.data.mongodb.core.query.Query.class), eq(Publication.class));
    }
    @Test void studentHttpListWithVersionFilterIsForbiddenAndNeverReachesTheService() throws Exception {
        var boundary = mock(KnowledgeCheckPublicationService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new KnowledgeCheckPublicationController(boundary)).build();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("student", "test",
                        List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_STUDENT"))));
        try {
            mvc.perform(get("/api/v1/knowledge-check/publications").param("roadmapId", "r").param("nodeId", "n").param("versionId", "v1"))
                    .andExpect(status().isForbidden());
            verifyNoInteractions(boundary);
        } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
    }
    @Test void publishingAgainAddsAReceiptAndNeverUpdatesTheOlderOne() {
        service.approve(actor, "draft", 0);
        var first = service.publish(actor, "draft", 0, settings);
        var edited = new KnowledgeCheckDraft("draft", actor.userId(), source, draft.items(), Instant.EPOCH, Instant.now(), 1, Status.ACTIVE, null);
        when(store.find("draft")).thenReturn(Optional.of(edited));
        service.approve(actor, "draft", 1);
        var second = service.publish(actor, "draft", 1, settings);

        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(first.editRevision()).isZero();
        assertThat(second.editRevision()).isEqualTo(1);
        assertThat(storage.get(Publication.class.toString() + first.id())).isEqualTo(first);
        assertThat(inserted.stream().filter(Publication.class::isInstance)).hasSize(2);
        var writes = org.mockito.Mockito.mockingDetails(mongo).getInvocations().stream().map(i -> i.getMethod().getName()).toList();
        assertThat(writes).noneMatch(n -> n.startsWith("save") || n.startsWith("remove") || n.startsWith("update")
                || n.startsWith("upsert") || n.startsWith("replace") || n.startsWith("findAnd"));
    }
    // ---- D02 (confirmed 23/10/2026): required/optional lives at set level only (2.3) ----
    private void registerDraft(String id, List<Item> items) {
        var d = new KnowledgeCheckDraft(id, actor.userId(), source, items, Instant.EPOCH, Instant.EPOCH);
        when(store.find(id)).thenReturn(Optional.of(d));
    }
    private void assertRejected(String id, Settings s) {
        assertThatThrownBy(() -> service.publish(actor, id, 0, s)).isInstanceOfSatisfying(DraftException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.INVALID_REQUEST));
    }
    @Test void requiredFlagIsDemandedOnlyForThePartsThatExist() {
        registerDraft("quizOnly", List.of(draft.items().get(0), draft.items().get(1)));
        registerDraft("cardsOnly", List.of(draft.items().get(2)));
        service.approve(actor, "quizOnly", 0); service.approve(actor, "cardsOnly", 0);

        assertRejected("quizOnly", new Settings("T", 20, 2, null, false));   // quiz part exists but its flag is missing
        assertThat(service.publish(actor, "quizOnly", 0, new Settings("T", 20, 2, true, null)).settings().quizRequired()).isTrue();
        assertRejected("cardsOnly", new Settings("T", 20, 2, true, null));   // flashcard part exists but its flag is missing
        assertThat(service.publish(actor, "cardsOnly", 0, new Settings("T", 20, 2, null, false)).settings().flashcardRequired()).isFalse();

        service.approve(actor, "draft", 0);                                  // mixed draft needs both flags
        assertRejected("draft", new Settings("T", 20, 2, true, null));
        assertRejected("draft", new Settings("T", 20, 2, null, false));
    }
    @Test void requiredValuesAreStoredOnTheQuizAndTheFlashcardSetNotOnQuestionsOrCards() {
        service.approve(actor, "draft", 0);
        var receipt = service.publish(actor, "draft", 0, new Settings("Java test", 20, 2, true, false));

        assertThat(receipt.settings().quizRequired()).isTrue();
        assertThat(receipt.settings().flashcardRequired()).isFalse();
        var quiz = inserted.stream().filter(Quiz.class::isInstance).map(Quiz.class::cast).findFirst().orElseThrow();
        var cards = inserted.stream().filter(FlashcardSet.class::isInstance).map(FlashcardSet.class::cast).findFirst().orElseThrow();
        assertThat(quiz.getKnowledgeCheckRequired()).isTrue();
        assertThat(cards.getKnowledgeCheckRequired()).isFalse();
        for (Class<?> unit : List.of(Question.class, com.techmap.learning.entity.Option.class, FlashcardSet.Card.class, Item.class)) {
            assertThat(Arrays.stream(unit.getDeclaredFields()).map(f -> f.getName().toLowerCase()))
                    .as(unit.getSimpleName() + " has no per-item required flag").noneMatch(n -> n.contains("required"));
        }
    }
    @Test void publishingCreatesOnlyAssessmentArtifactsAndNoCompletionOrProgressRecords() {
        service.approve(actor, "draft", 0);
        service.publish(actor, "draft", 0, settings);
        assertThat(inserted).allSatisfy(doc -> assertThat(doc).isInstanceOfAny(
                Approval.class, Publication.class, Quiz.class, Question.class, FlashcardSet.class));
    }
    @Test void controllerPassesTheOptionalVersionIdThrough() throws Exception {
        var boundary = mock(KnowledgeCheckPublicationService.class);
        when(boundary.list(any(), anyString(), anyString(), any())).thenReturn(List.of());
        var mvc = MockMvcBuilders.standaloneSetup(new KnowledgeCheckPublicationController(boundary)).build();
        var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("t").header("alg", "none").subject(actor.userId()).build();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt,
                        List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_TEACHER"))));
        try {
            mvc.perform(get("/api/v1/knowledge-check/publications").param("roadmapId", "r").param("nodeId", "n").param("versionId", "v1"))
                    .andExpect(status().isOk());
            verify(boundary).list(any(), eq("r"), eq("n"), eq("v1"));
            mvc.perform(get("/api/v1/knowledge-check/publications").param("roadmapId", "r").param("nodeId", "n")).andExpect(status().isOk());
            verify(boundary).list(any(), eq("r"), eq("n"), isNull());
        } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
    }
}
