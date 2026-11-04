package com.techmap.roadmap;

import com.techmap.roadmap.config.security.JwtAuthenticationEntryPoint;
import com.techmap.roadmap.config.security.SecurityConfig;
import com.techmap.roadmap.controller.EmbeddingSourceController;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EmbeddingSourceController.class)
@Import({SecurityConfig.class, JwtAuthenticationEntryPoint.class})
class EmbeddingSourceSecurityTest {
    @Autowired MockMvc mvc;
    @MockBean RoadMapRepository roadmaps;

    @Test void internalSnapshotFailsClosedWhenServiceIdentityIsNotConfigured() throws Exception {
        mvc.perform(get("/internal/embedding-sources/r")).andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/embedding-sources/r").header("Authorization", "Bearer forged.token.signature"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(roadmaps);
    }

    @Test void authorizationRejectsAuthenticatedPrincipalWithoutRequiredScope() throws Exception {
        mvc.perform(get("/internal/embedding-sources/r")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_openid"))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(roadmaps);
    }
}
