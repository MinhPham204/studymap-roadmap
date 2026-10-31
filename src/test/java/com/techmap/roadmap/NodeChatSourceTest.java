package com.techmap.roadmap;

import com.techmap.roadmap.controller.RoadmapNodeChatSourceController;
import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.enums.*;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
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
    RoadmapNodeChatSourceController controller = new RoadmapNodeChatSourceController(repo);
    RoadMap root;
    @BeforeEach void setup() {
        root = RoadMap.builder().ownerId("owner").sourceRevision(2L)
                .nodes(List.of(Node.builder().nodeId("n").content("<p>HashMap &amp; Java</p><script>hidden()</script>").build())).build();
        when(repo.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.of(root));
    }
    void login(String id) { SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(id, "ignored", List.of())); }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    @Test void ownerGetsCurrentSourceWithoutWritesAndRevisionDetectsABA() {
        login("owner"); var source = controller.source("r", "n").getResult();
        assertThat(source.plainText()).contains("HashMap & Java").doesNotContain("hidden");
        root.setSourceRevision(4L);
        assertThat(controller.source("r", "n").getResult().revision()).isNotEqualTo(source.revision());
        verify(repo, never()).save(any()); verify(repo, never()).findById(anyString());
    }
    @Test void explicitReadAndPublicFollowLegacyReaderPermission() {
        login("learner"); root.setPermissions(List.of(RoadMapAccessPermission.builder().userId("learner").permission(ERoadMapPermission.VIEW).build()));
        assertThat(controller.source("r", "n").getResult().nodeId()).isEqualTo("n");
        root.setPermissions(List.of()); root.setScope(EAccessStatusRoadmap.PUBLIC);
        assertThat(controller.source("r", "n").getResult().roadmapId()).isEqualTo("r");
    }
    @Test void controllerRejectsMissingAuthForeignUserMissingNodeAndDeletedRoot() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
        mvc.perform(get("/api/roadmap/r/nodes/n/chat-source")).andExpect(status().isUnauthorized());
        login("outside"); mvc.perform(get("/api/roadmap/r/nodes/n/chat-source")).andExpect(status().isForbidden());
        login("owner"); mvc.perform(get("/api/roadmap/r/nodes/other/chat-source")).andExpect(status().isNotFound());
        when(repo.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.empty());
        mvc.perform(get("/api/roadmap/r/nodes/n/chat-source")).andExpect(status().isNotFound());
        verify(repo, never()).save(any());
    }
}
