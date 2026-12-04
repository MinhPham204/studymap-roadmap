package com.techmap.roadmap;

import com.techmap.roadmap.controller.RoadmapNodeChatSourceController;
import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.service.NodeContentSourceResolver;
import com.techmap.roadmap.service.impl.RoadmapDraftService;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.springframework.data.mongodb.core.MongoTemplate;
import com.techmap.roadmap.enums.*;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.learning.mylearning.MyLearningAccess;
import com.techmap.shared.exception.GlobalExceptionHandler;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class NodeChatSourceTest {
    RoadMapRepository repo = mock(RoadMapRepository.class);
    MyLearningAccess learningAccess = mock(MyLearningAccess.class);
    MongoTemplate mongo = mock(MongoTemplate.class);
    RoadmapVersionService versions = mock(RoadmapVersionService.class);
    NodeContentSourceResolver resolver = new NodeContentSourceResolver(mongo, new RoadmapDraftService(mongo, versions), versions);
    RoadmapNodeChatSourceController controller = new RoadmapNodeChatSourceController(repo, learningAccess, resolver);
    RoadMap root;
    @BeforeEach void setup() {
        root = RoadMap.builder().ownerId("owner").sourceRevision(2L)
                .nodes(List.of(Node.builder().nodeId("n").content("<p>HashMap &amp; Java</p><script>hidden()</script>").build())).build();
        root.setId("r");
        when(versions.getCurrent("r")).thenThrow(new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND));
        when(repo.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.of(root));
    }
    void login(String id) { SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(id, "ignored", List.of())); }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    @Test void ownerSeedsFromRootWithoutWritesAndRevisionTracksOnlyNodeContent() {
        login("owner"); var source = controller.source("r", "n").getResult();
        assertThat(source.plainText()).contains("HashMap & Java").doesNotContain("hidden");
        root.setSourceRevision(4L);
        root.setNodes(List.of(root.getNodes().getFirst(), node("other", "Other", "another lesson")));
        assertThat(controller.source("r", "n").getResult().revision()).isEqualTo(source.revision());
        root.setNodes(List.of(node("n", "Updated", "<p>edited</p>")));
        assertThat(controller.source("r", "n").getResult().revision()).isNotEqualTo(source.revision());
        verify(mongo, never()).insert(any(RoadmapDraft.class));
        verify(repo, never()).save(any()); verify(repo, never()).findById(anyString());
    }
    @Test void explicitReadAndPublicFollowLegacyReaderPermission() {
        doReturn(published(node("n", "Published node", "published"))).when(versions).getCurrent("r");
        login("learner"); root.setPermissions(List.of(RoadMapAccessPermission.builder().userId("learner").permission(ERoadMapPermission.VIEW).build()));
        assertThat(controller.source("r", "n").getResult().nodeId()).isEqualTo("n");
        root.setPermissions(List.of()); root.setScope(EAccessStatusRoadmap.PUBLIC);
        assertThat(controller.source("r", "n").getResult().roadmapId()).isEqualTo("r");
    }
    @Test void publishedChatSourceUsesAuthorizedPublishedGraphAndItsEdges() {
        login("learner");
        var previous = node("prev", "Published previous", "<p>Published prerequisite</p>");
        var current = node("n", "Published node", "<p>Published lesson text</p>");
        var next = node("next", "Published next", "<p>Published follow-up</p>");
        var published = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .name("Published roadmap").checkpointSequence(9).nodes(List.of(previous, current, next))
                .edges(List.of(edge("p", "prev", "n"), edge("n", "n", "next"))).build();
        when(learningAccess.load("learner", "r", null)).thenReturn(new MyLearningAccess.Source(published, null));
        var source = controller.publishedSource("r", "n").getResult();
        assertThat(source.roadmapName()).isEqualTo("Published roadmap");
        assertThat(source.nodeLabel()).isEqualTo("Published node");
        assertThat(source.plainText()).isEqualTo("Published lesson text");
        assertThat(source.revision()).startsWith("current-r9:");
        assertThat(source.neighbors()).extracting(RoadmapNodeChatSourceController.Neighbor::nodeId).containsExactly("prev", "next");
        assertThat(source.neighbors()).extracting(RoadmapNodeChatSourceController.Neighbor::excerpt)
                .containsExactly("Published prerequisite", "Published follow-up");
        verifyNoInteractions(repo);
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
        try {
            mvc.perform(get("/api/roadmap/r/nodes/n/chat-source").param("published", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.result.plainText").value("Published lesson text"));
        } catch (Exception failure) { throw new AssertionError(failure); }
    }
    private static Node node(String id, String label, String html) { return Node.builder().nodeId(id).label(label).content(html).build(); }
    private static Edge edge(String id, String from, String to) { return Edge.builder().edgeId(id).source(from).target(to).build(); }

    @Test void legacyFieldsKeepTheirValuesAndNodeWithoutEdgesStillGetsRoadmapContext() {
        login("owner"); root.setName("Java Backend");
        root.setNodes(List.of(Node.builder().nodeId("n").label("03. Collections").content("<p>HashMap &amp; Java</p>").build()));
        var source = controller.source("r", "n").getResult();
        assertThat(source.roadmapId()).isEqualTo("r"); assertThat(source.nodeId()).isEqualTo("n");
        assertThat(source.plainText()).isEqualTo("HashMap & Java");
        assertThat(source.revision()).startsWith("draft-content:");
        assertThat(source.roadmapName()).isEqualTo("Java Backend"); assertThat(source.nodeLabel()).isEqualTo("03. Collections");
        assertThat(source.neighbors()).isEmpty();
    }

    @Test void previousAndNextComeFromEdgesWithCleanBoundedExcerpts() {
        login("owner");
        String longText = "<p>" + "Set không chứa phần tử trùng. ".repeat(40) + "</p><script>secret()</script>";
        root.setNodes(List.of(node("a", "02. OOP", longText), node("n", "03. Collections", "<p>Map</p>"), node("c", "04. Spring", "<h2>DI</h2><p>Dependency &amp; injection</p>")));
        root.setEdges(List.of(edge("e1", "a", "n"), edge("e2", "n", "c")));
        var neighbors = controller.source("r", "n").getResult().neighbors();
        assertThat(neighbors).extracting(RoadmapNodeChatSourceController.Neighbor::relation).containsExactly("PREVIOUS", "NEXT");
        var previous = neighbors.get(0);
        assertThat(previous.nodeId()).isEqualTo("a"); assertThat(previous.label()).isEqualTo("02. OOP");
        assertThat(previous.excerpt().length()).isLessThanOrEqualTo(400);
        assertThat(previous.excerpt()).startsWith("Set không chứa").doesNotContain("secret").doesNotContain("<");
        assertThat(neighbors.get(1).excerpt()).isEqualTo("DI Dependency & injection");
    }

    @Test void danglingSelfDuplicateEdgesAndTheLimitPerSideAreHandled() {
        login("owner");
        var nodes = new ArrayList<Node>(List.of(node("n", "me", "<p>x</p>")));
        var edges = new ArrayList<Edge>();
        for (int i = 1; i <= 5; i++) { nodes.add(node("p" + i, "prev" + i, "<p>p</p>")); edges.add(edge("ep" + i, "p" + i, "n")); }
        edges.add(edge("dup", "p1", "n")); edges.add(edge("ghost", "missing", "n")); edges.add(edge("self", "n", "n"));
        root.setNodes(nodes); root.setEdges(edges);
        var neighbors = controller.source("r", "n").getResult().neighbors();
        assertThat(neighbors).extracting(RoadmapNodeChatSourceController.Neighbor::nodeId).containsExactly("p1", "p2", "p3");
        assertThat(neighbors).noneMatch(n -> "n".equals(n.nodeId()) || "missing".equals(n.nodeId()));
    }

    @Test void neighborsAreNeverReturnedWithoutReadAccessAndNothingIsWritten() throws Exception {
        root.setNodes(List.of(node("a", "secret neighbour", "<p>private</p>"), node("n", "me", "<p>x</p>")));
        root.setEdges(List.of(edge("e", "a", "n")));
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
        login("outside");
        mvc.perform(get("/api/roadmap/r/nodes/n/chat-source")).andExpect(status().isForbidden())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret neighbour"))));
        login("owner");
        mvc.perform(get("/api/roadmap/r/nodes/n/chat-source")).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.neighbors[0].label").value("secret neighbour"))
                .andExpect(jsonPath("$.result.plainText").value("x"));
        verify(repo, never()).save(any());
    }

    @Test void controllerRejectsMissingAuthForeignUserMissingNodeAndDeletedRoot() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(get("/api/roadmap/r/nodes/n/chat-source")).andExpect(status().isUnauthorized());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("outside", "ignored",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_TEACHER"))));
        mvc.perform(get("/api/roadmap/r/nodes/n/chat-source")).andExpect(status().isForbidden());
        verifyNoInteractions(mongo, versions);
        login("owner"); mvc.perform(get("/api/roadmap/r/nodes/other/chat-source")).andExpect(status().isNotFound());
        when(repo.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.empty());
        mvc.perform(get("/api/roadmap/r/nodes/n/chat-source")).andExpect(status().isNotFound());
        verify(repo, never()).save(any());
    }
    @Test void editorAndReaderUseTheirOwnGraphAndDoNotFallBackForMissingNodes() {
        root.setPermissions(List.of(
                RoadMapAccessPermission.builder().userId("editor").permission(ERoadMapPermission.EDIT).build(),
                RoadMapAccessPermission.builder().userId("learner").permission(ERoadMapPermission.VIEW).build()));
        when(mongo.findById("r", RoadmapDraft.class)).thenReturn(RoadmapDraft.builder().name("Draft")
                .nodes(List.of(node("n", "Draft label", "<p>draft</p>"), node("added", "New node", "<p>new</p>")))
                .edges(List.of(edge("e", "n", "added"))).build());
        doReturn(published(node("n", "Published label", "<p>published</p>"),
                node("removed", "Old node", "old"))).when(versions).getCurrent("r");

        login("editor");
        var draft = controller.source("r", "n").getResult();
        assertThat(draft.roadmapName()).isEqualTo("Draft");
        assertThat(draft.nodeLabel()).isEqualTo("Draft label");
        assertThat(draft.revision()).startsWith("draft-content:");
        assertThat(draft.neighbors()).extracting(RoadmapNodeChatSourceController.Neighbor::nodeId).containsExactly("added");
        assertSourceMissing("removed");
        verifyNoInteractions(versions);

        login("learner");
        var published = controller.source("r", "n").getResult();
        assertThat(published.roadmapName()).isEqualTo("Published");
        assertThat(published.plainText()).isEqualTo("published");
        assertThat(published.revision()).startsWith("published-content:");
        assertThat(published.neighbors()).isEmpty();
        assertSourceMissing("added");
        assertThat(controller.source("r", "removed").getResult().plainText()).isEqualTo("old");
        verify(mongo, times(2)).findById("r", RoadmapDraft.class);
        verifyNoMoreInteractions(mongo);
    }

    @Test void ownerWithoutDraftUsesPublishedSeedAndReaderWithoutPublishedGets404() {
        doReturn(published(node("n", "Seed", "published seed"))).when(versions).getCurrent("r");
        login("owner");
        assertThat(controller.source("r", "n").getResult().plainText()).isEqualTo("published seed");
        verify(mongo).findById("r", RoadmapDraft.class);
        verifyNoMoreInteractions(mongo);

        root.setScope(EAccessStatusRoadmap.PUBLIC);
        doThrow(new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND)).when(versions).getCurrent("r");
        login("learner");
        assertSourceMissing("n");
        verifyNoMoreInteractions(mongo);
    }

    private void assertSourceMissing(String nodeId) {
        assertThatThrownBy(() -> controller.source("r", nodeId)).isInstanceOfSatisfying(AppException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CHAT_SOURCE_NOT_FOUND));
    }

    private RoadmapPublishedResponse published(Node... nodes) {
        return RoadmapPublishedResponse.builder().publishEventId("publish-event").name("Published").nodes(List.of(nodes)).edges(List.of()).build();
    }
}
