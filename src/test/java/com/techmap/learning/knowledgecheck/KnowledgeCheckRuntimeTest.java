package com.techmap.learning.knowledgecheck;

import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.service.NodeContentSourceResolver;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;

class KnowledgeCheckRuntimeTest {
    private final Actor owner = new Actor("teacher-a", true);
    private final RoadMapRepository repo = mock(RoadMapRepository.class);
    private final NodeContentSourceResolver resolver = mock(NodeContentSourceResolver.class);
    private final StoredNodeKnowledgeCheckSource source = new StoredNodeKnowledgeCheckSource(repo, null, null, resolver);
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    private RoadMap roadmap(String content) {
        RoadMap roadmap = RoadMap.builder().ownerId(owner.userId())
                .nodes(List.of(Node.builder().nodeId("node").label("Do not use title").content(content).build())).build();
        roadmap.setId("roadmap");
        when(repo.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(roadmap));
        when(resolver.draft(roadmap)).thenReturn(RoadmapDraft.builder().nodes(roadmap.getNodes()).build());
        return roadmap;
    }
    private SourceRef ref() { return source.current(owner, "roadmap", "node"); }
    private Item question() { return new Item("q", Type.SHORT_ANSWER, "Q", "A", "Why", List.of()); }
    private KnowledgeCheckDraft draft() {
        return new KnowledgeCheckDraft("d1", owner.userId(), ref(), List.of(question()), Instant.EPOCH, Instant.EPOCH);
    }

    @Test void sourceUsesStoredContentChecksOwnerNodeAndDetectsChangesWithoutWriting() {
        var roadmap = roadmap("<p>String &amp; Java</p><script>ignore()</script>");
        var ref = ref();
        assertThat(ref.revision()).startsWith("draft-content:b1-content-sha256:");
        assertThat(source.loadForEditing(owner, ref).plainText()).contains("String & Java").doesNotContain("ignore()");
        assertThatThrownBy(() -> source.current(new Actor("teacher-b", true), "roadmap", "node"))
                .isInstanceOfSatisfying(DraftException.class, e -> assertThat(e.reason()).isEqualTo(Reason.FORBIDDEN));
        assertThatThrownBy(() -> source.current(owner, "roadmap", "other")).isInstanceOf(DraftException.class);
        roadmap.getNodes().getFirst().setContent("Changed");
        assertThatThrownBy(() -> source.loadForEditing(owner, ref)).isInstanceOfSatisfying(DraftException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.SOURCE_CHANGED));
        verify(repo, never()).save(any());
    }

    @Test void publishedCannotBeFakedByRoadmapPublicScope() {
        roadmap("Text");
        assertThatThrownBy(() -> source.loadForEditing(owner,
                new SourceRef("roadmap", "node", SourceKind.PUBLISHED, "r1", "v1")))
                .isInstanceOfSatisfying(DraftException.class, e -> assertThat(e.reason()).isEqualTo(Reason.SOURCE_UNAVAILABLE));
        verify(repo, never()).findByIdAndIsDeletedFalse(anyString());
    }

    @Test void mapperReusesModelsPrivatelyAndLeavesD02Unset() {
        roadmap("Text");
        var choice = new Item("mcq", Type.MULTIPLE_CHOICE, "Q", "a", "Why",
                List.of(new Option("a", "Yes", true), new Option("b", "No", false)));
        var card = new Item("fc", Type.FLASHCARD, "Front", "Back", "Hint", List.of());
        var d = new KnowledgeCheckDraft("d1", owner.userId(), ref(), List.of(choice, card), Instant.EPOCH, Instant.EPOCH);
        var mapped = KnowledgeCheckEntityMapper.map(d);
        assertThat(mapped.quiz().getVisible()).isFalse();
        assertThat(mapped.quiz().getQuestions()).hasSize(1);
        assertThat(mapped.quiz().getQuestions().getFirst().getOptions().getFirst().getId()).isEqualTo("a");
        assertThat(mapped.flashcards().getVisible()).isFalse();
        assertThat(mapped.flashcards().getCards().getFirst().getBackContent()).isEqualTo("Back");
        assertThat(mapped.quizRequiredDefault()).isNull();
        assertThat(mapped.flashcardRequiredDefault()).isNull();
    }

    @Test void mongoReplacementIsOneConditionalWriteAndKeepsOldSnapshot() {
        roadmap("Text");
        var mongo = mock(MongoTemplate.class);
        var store = new MongoKnowledgeCheckDraftStore(mongo);
        var d = draft();
        var family = new MongoKnowledgeCheckDraftStore.Family("d1", 3, List.of(KnowledgeCheckEntityMapper.map(d)));
        when(mongo.findOne(any(Query.class), eq(MongoKnowledgeCheckDraftStore.Family.class))).thenReturn(family);
        when(mongo.findAndReplace(any(Query.class), any(MongoKnowledgeCheckDraftStore.Family.class),
                any(FindAndReplaceOptions.class))).thenReturn(family);
        var next = new KnowledgeCheckDraft("d2", owner.userId(), ref(), List.of(question()), Instant.EPOCH, Instant.EPOCH);
        assertThat(store.replace(d, d.supersededBy("d2", Instant.EPOCH), next)).isTrue();
        var query = ArgumentCaptor.forClass(Query.class);
        var captured = ArgumentCaptor.forClass(MongoKnowledgeCheckDraftStore.Family.class);
        verify(mongo, times(1)).findAndReplace(query.capture(), captured.capture(), any(FindAndReplaceOptions.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("revision", 3L);
        assertThat(captured.getValue().revision()).isEqualTo(4);
        assertThat(captured.getValue().records()).hasSize(2);
        assertThat(captured.getValue().records().getFirst().draft().status()).isEqualTo(Status.SUPERSEDED);
        verify(mongo, never()).insert(any(Object.class));
    }

    @Test void mongoConflictAndWriteFailureDoNotRunAdditionalWrites() {
        roadmap("Text");
        var mongo = mock(MongoTemplate.class);
        var store = new MongoKnowledgeCheckDraftStore(mongo);
        var d = draft();
        var family = new MongoKnowledgeCheckDraftStore.Family("d1", 3, List.of(KnowledgeCheckEntityMapper.map(d)));
        when(mongo.findOne(any(Query.class), eq(MongoKnowledgeCheckDraftStore.Family.class))).thenReturn(family);
        assertThat(store.update(d, d)).isFalse();
        when(mongo.findAndReplace(any(Query.class), any(MongoKnowledgeCheckDraftStore.Family.class),
                any(FindAndReplaceOptions.class)))
                .thenThrow(new IllegalStateException("private size error"));
        assertThatThrownBy(() -> store.update(d, d)).isInstanceOf(IllegalStateException.class);
        verify(mongo, never()).save(any(Object.class));
        verify(mongo, never()).insert(any(Object.class));
    }

    @Test void privateFamilyRoundTripsThroughMongoConverterWithoutDatabase() throws Exception {
        roadmap("Text");
        var conversions = org.springframework.data.mongodb.core.convert.MongoCustomConversions.create(adapter -> {});
        var context = new org.springframework.data.mongodb.core.mapping.MongoMappingContext();
        context.setSimpleTypeHolder(conversions.getSimpleTypeHolder()); context.afterPropertiesSet();
        var converter = new org.springframework.data.mongodb.core.convert.MappingMongoConverter(
                org.springframework.data.mongodb.core.convert.NoOpDbRefResolver.INSTANCE, context);
        converter.setCustomConversions(conversions); converter.afterPropertiesSet();
        var family = new MongoKnowledgeCheckDraftStore.Family("d1", 1, List.of(KnowledgeCheckEntityMapper.map(draft())));
        var encoded = new org.bson.Document();
        converter.write(family, encoded);
        var restored = converter.read(MongoKnowledgeCheckDraftStore.Family.class, encoded);
        assertThat(restored.records().getFirst().draft()).isEqualTo(family.records().getFirst().draft());
        assertThat(restored.records().getFirst().quiz().getVisible()).isFalse();
        var queryMapper = new org.springframework.data.mongodb.core.convert.QueryMapper(converter);
        var mapped = queryMapper.getMappedObject(Query.query(org.springframework.data.mongodb.core.query.Criteria
                .where("records.draft.id").is("d1")).getQueryObject(), context.getPersistentEntity(MongoKnowledgeCheckDraftStore.Family.class));
        assertThat(mapped).containsEntry("records.draft._id", "d1");
    }

    private void login(String user, boolean teacher) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, "ignored",
                List.of(new SimpleGrantedAuthority(teacher ? "ROLE_TEACHER" : "ROLE_STUDENT"))));
    }

    @Test void catalogueFiltersEachRecordByOwnerExactRevisionAndActiveStatus() {
        roadmap("Text");
        var mongo = mock(MongoTemplate.class);
        var current = draft();
        var foreign = new KnowledgeCheckDraft("foreign", "teacher-b", current.source(), current.items(), Instant.EPOCH, Instant.EPOCH);
        var stale = new KnowledgeCheckDraft("stale", owner.userId(), new SourceRef("roadmap", "node", SourceKind.DRAFT, "old", null), current.items(), Instant.EPOCH, Instant.EPOCH);
        var superseded = current.supersededBy("new", Instant.now());
        var second = new KnowledgeCheckDraft("second", owner.userId(), current.source(), current.items(), Instant.now(), Instant.now());
        when(mongo.find(any(Query.class), eq(MongoKnowledgeCheckDraftStore.Family.class))).thenReturn(List.of(
                new MongoKnowledgeCheckDraftStore.Family("family", 0, List.of(current, foreign, stale, superseded, second).stream().map(KnowledgeCheckEntityMapper::map).toList())));
        var store = new MongoKnowledgeCheckDraftStore(mongo);
        assertThat(store.list(owner.userId(), current.source())).extracting(KnowledgeCheckDraft::id).containsExactly("second", "d1");
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(MongoKnowledgeCheckDraftStore.Family.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("records.draft.ownerId", owner.userId());
        verify(mongo, never()).insert(any(Object.class));
    }

    @Test void catalogueChecksTeacherAndRoadmapOwnerBeforeListing() throws Exception {
        roadmap("Text");
        var store = mock(MongoKnowledgeCheckDraftStore.class);
        var service = new KnowledgeCheckDraftService(source, mock(GenerationPort.class), store);
        var mvc = MockMvcBuilders.standaloneSetup(new KnowledgeCheckController(service, source, store)).build();
        login("student", false);
        mvc.perform(get("/api/v1/knowledge-check/drafts").param("roadmapId", "roadmap").param("nodeId", "node")).andExpect(status().isForbidden());
        login("teacher-b", true);
        mvc.perform(get("/api/v1/knowledge-check/drafts").param("roadmapId", "roadmap").param("nodeId", "node")).andExpect(status().isForbidden());
        verifyNoInteractions(store);
        login(owner.userId(), true);
        when(store.list(owner.userId(), ref())).thenReturn(List.of());
        mvc.perform(get("/api/v1/knowledge-check/drafts").param("roadmapId", "roadmap").param("nodeId", "node"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").isEmpty());
    }

    @Test void httpOutOfCreditAnswers402WithTheReasonAndSavesNothing() throws Exception {
        roadmap("Text");
        var store = mock(MongoKnowledgeCheckDraftStore.class);
        var service = new KnowledgeCheckDraftService(source, (s, t, d) -> { throw new DraftException(Reason.INSUFFICIENT_CREDITS); }, store);
        var mvc = MockMvcBuilders.standaloneSetup(new KnowledgeCheckController(service, source, store)).build();
        login(owner.userId(), true);
        var json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        var request = new KnowledgeCheckController.GenerateRequest(ref(), Set.of(Type.SHORT_ANSWER), Difficulty.EASY);

        mvc.perform(post("/api/v1/knowledge-check/drafts").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.message").value("INSUFFICIENT_CREDITS"));
        verify(store, never()).insert(any());
    }

    @Test void httpLearnerAndOtherTeacherCannotGenerateOrReadDraftById() throws Exception {
        roadmap("Text");
        var store = mock(MongoKnowledgeCheckDraftStore.class);
        var generator = mock(GenerationPort.class);
        var service = new KnowledgeCheckDraftService(source, generator, store);
        var mvc = MockMvcBuilders.standaloneSetup(new KnowledgeCheckController(service, source, store)).build();
        var ref = ref();
        var body = "{\"source\":{\"roadmapId\":\"roadmap\",\"nodeId\":\"node\",\"kind\":\"DRAFT\",\"revision\":\"" + ref.revision()
                + "\"},\"types\":[\"SHORT_ANSWER\"],\"difficulty\":\"EASY\"}";
        var publishBody = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(new KnowledgeCheckController.PublishRequest(ref));
        login("student", false);
        mvc.perform(post("/api/v1/knowledge-check/versions").contentType(MediaType.APPLICATION_JSON).content(publishBody)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/knowledge-check/versions").param("roadmapId", "roadmap")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/knowledge-check/drafts").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        login("teacher-b", true);
        mvc.perform(post("/api/v1/knowledge-check/versions").contentType(MediaType.APPLICATION_JSON).content(publishBody)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/knowledge-check/versions").param("roadmapId", "roadmap")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/knowledge-check/drafts").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        var saved = draft();
        when(store.find("d1")).thenReturn(Optional.of(saved));
        mvc.perform(get("/api/v1/knowledge-check/drafts/d1")).andExpect(status().isForbidden());
        verifyNoInteractions(generator);
        verify(store, never()).insert(any());
    }

    @Test void httpOwnerGetsQuizPreviewWithoutDraftWrite() throws Exception {
        roadmap("Text");
        var store = mock(MongoKnowledgeCheckDraftStore.class);
        var generator = mock(GenerationPort.class);
        when(generator.generate(any(), anySet(), any(), anyMap())).thenReturn(List.of(question()));
        var service = new KnowledgeCheckDraftService(source, generator, store);
        var mvc = MockMvcBuilders.standaloneSetup(new KnowledgeCheckController(service, source, store)).build();
        var json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        var request = new KnowledgeCheckController.GenerateRequest(ref(), Set.of(Type.SHORT_ANSWER), Difficulty.EASY);

        login(owner.userId(), true);
        mvc.perform(post("/api/v1/knowledge-check/quiz-preview").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.items[0].answer").value("A"));
        verify(generator).generate(any(), anySet(), any(), anyMap());
        verifyNoInteractions(store);
    }

    @Test void httpOwnerGeneratesSavesEmptyAndReadsAgainWithoutProviderOrDB() throws Exception {
        roadmap("Text");
        var store = mock(MongoKnowledgeCheckDraftStore.class);
        when(store.insert(any())).thenReturn(true); when(store.update(any(), any())).thenReturn(true);
        var service = new KnowledgeCheckDraftService(source, (s, t, d) -> List.of(question()), store);
        var mvc = MockMvcBuilders.standaloneSetup(new KnowledgeCheckController(service, source, store)).build();
        login(owner.userId(), true);
        var json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        var request = new KnowledgeCheckController.GenerateRequest(ref(), Set.of(Type.SHORT_ANSWER), Difficulty.EASY);
        mvc.perform(post("/api/v1/knowledge-check/drafts").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.items[0].answer").value("A"));
        var saved = draft();
        when(store.find("d1")).thenReturn(Optional.of(saved));
        mvc.perform(put("/api/v1/knowledge-check/drafts/d1").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new KnowledgeCheckController.SaveRequest(ref(), List.of()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.items").isEmpty());
        var emptied = new KnowledgeCheckDraft("d1", owner.userId(), request.source(), List.of(), Instant.EPOCH, Instant.EPOCH);
        when(store.find("d1")).thenReturn(Optional.of(emptied));
        mvc.perform(get("/api/v1/knowledge-check/drafts/d1")).andExpect(status().isOk()).andExpect(jsonPath("$.result.items").isEmpty());
    }
}
