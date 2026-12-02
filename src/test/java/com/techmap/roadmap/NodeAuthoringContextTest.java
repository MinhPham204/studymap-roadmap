package com.techmap.roadmap;

import com.techmap.roadmap.controller.RoadmapNodeAuthoringContextController;
import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.enums.*;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.GlobalExceptionHandler;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class NodeAuthoringContextTest {
    static final String PATH = "/api/roadmap/r/nodes/%s/authoring-context";

    final RoadMapRepository repo = mock(RoadMapRepository.class);
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new RoadmapNodeAuthoringContextController(repo, mongo))
            .setControllerAdvice(new GlobalExceptionHandler()).build();
    RoadMap root;

    @BeforeEach void setup() {
        root = RoadMap.builder().ownerId("owner").name("Java Backend").description("Private plan")
                .nodes(List.of(Node.builder().nodeId("n").label("Collections").content("<p>secret lesson</p>").build()))
                .build();
        when(repo.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.of(root));
    }

    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    void login(String id) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(id, "ignored", List.of()));
    }

    void permit(String user, ERoadMapPermission permission) {
        root.setPermissions(List.of(RoadMapAccessPermission.builder().userId(user).permission(permission).build()));
    }

    void expectForbidden(String nodeId) throws Exception {
        mvc.perform(get(PATH.formatted(nodeId))).andExpect(status().isForbidden())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Collections"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Java Backend"))));
    }

    @Test void ownerReceivesOnlyTheLabelsNeededForDrafting() throws Exception {
        login("owner");
        mvc.perform(get(PATH.formatted("n"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1000))
                .andExpect(jsonPath("$.result.roadmapId").value("r"))
                .andExpect(jsonPath("$.result.nodeId").value("n"))
                .andExpect(jsonPath("$.result.roadmapName").value("Java Backend"))
                .andExpect(jsonPath("$.result.roadmapDescription").value("Private plan"))
                .andExpect(jsonPath("$.result.nodeLabel").value("Collections"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret lesson"))));
        // Without a Draft the current roadmap answers; the Draft lookup is the only Mongo call.
        verify(mongo).findById("r", RoadmapDraft.class);
        verifyNoMoreInteractions(mongo);
        verify(repo, never()).save(any());
    }

    @Test void labelsEditedInTheDraftWinOverTheCurrentRoadmap() throws Exception {
        when(mongo.findById("r", RoadmapDraft.class)).thenReturn(RoadmapDraft.builder().id("r").roadmapId("r")
                .name("Java Backend v2").description("Draft plan")
                .nodes(List.of(Node.builder().nodeId("n").label("Streams").build())).build());
        login("owner");
        mvc.perform(get(PATH.formatted("n"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.nodeLabel").value("Streams"))
                .andExpect(jsonPath("$.result.roadmapName").value("Java Backend v2"))
                .andExpect(jsonPath("$.result.roadmapDescription").value("Draft plan"));
    }

    @Test void aNodeMissingFromTheDraftStillComesFromTheCurrentRoadmap() throws Exception {
        when(mongo.findById("r", RoadmapDraft.class)).thenReturn(RoadmapDraft.builder().id("r").roadmapId("r")
                .name("Java Backend v2").nodes(List.of()).build());
        login("owner");
        mvc.perform(get(PATH.formatted("n"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.nodeLabel").value("Collections"))
                .andExpect(jsonPath("$.result.roadmapName").value("Java Backend v2"))
                .andExpect(jsonPath("$.result.roadmapDescription").value("Private plan"));
    }

    @Test void editorIsAllowed() throws Exception {
        permit("editor", ERoadMapPermission.EDIT);
        login("editor");
        mvc.perform(get(PATH.formatted("n"))).andExpect(status().isOk()).andExpect(jsonPath("$.result.nodeLabel").value("Collections"));
    }

    @Test void viewerIsRefused() throws Exception {
        permit("viewer", ERoadMapPermission.VIEW);
        login("viewer");
        expectForbidden("n");
    }

    @Test void publicScopeDoesNotGrantAuthoring() throws Exception {
        root.setScope(EAccessStatusRoadmap.PUBLIC);
        login("outsider");
        expectForbidden("n");
    }

    @Test void outsiderCannotTellExistingFromMissingNodes() throws Exception {
        login("outsider");
        expectForbidden("n");
        expectForbidden("missing");
        verifyNoInteractions(mongo);
    }

    @Test void anonymousCallerIsRejected() throws Exception {
        mvc.perform(get(PATH.formatted("n"))).andExpect(status().isUnauthorized());
        verifyNoInteractions(repo, mongo);
    }

    @Test void deletedOrUnknownRoadmapIsNotFound() throws Exception {
        when(repo.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.empty());
        login("owner");
        mvc.perform(get(PATH.formatted("n"))).andExpect(status().isNotFound());
        verifyNoInteractions(mongo);
    }

    @Test void nodeThatOnlyExistsInTheDraftUsesDraftLabels() throws Exception {
        when(mongo.findById("r", RoadmapDraft.class)).thenReturn(RoadmapDraft.builder().id("r").roadmapId("r")
                .name("Java Backend v2").description("Draft plan")
                .nodes(List.of(Node.builder().nodeId("new").label("Streams").build())).build());
        login("owner");
        mvc.perform(get(PATH.formatted("new"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.nodeLabel").value("Streams"))
                .andExpect(jsonPath("$.result.roadmapName").value("Java Backend v2"))
                .andExpect(jsonPath("$.result.roadmapDescription").value("Draft plan"));
    }

    @Test void draftWithoutMetadataFallsBackToTheCurrentRoadmap() throws Exception {
        when(mongo.findById("r", RoadmapDraft.class)).thenReturn(RoadmapDraft.builder().id("r").roadmapId("r")
                .nodes(List.of(Node.builder().nodeId("new").label("Streams").build())).build());
        login("owner");
        mvc.perform(get(PATH.formatted("new"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.roadmapName").value("Java Backend"))
                .andExpect(jsonPath("$.result.roadmapDescription").value("Private plan"));
    }

    @Test void unknownNodeIsNotFoundAndReadingNeverCreatesADraft() throws Exception {
        login("owner");
        mvc.perform(get(PATH.formatted("missing"))).andExpect(status().isNotFound());
        verify(mongo).findById("r", RoadmapDraft.class);
        // The only Mongo call is the read above: nothing is inserted, saved or updated.
        verifyNoMoreInteractions(mongo);
        verify(repo, never()).save(any());
    }
}
