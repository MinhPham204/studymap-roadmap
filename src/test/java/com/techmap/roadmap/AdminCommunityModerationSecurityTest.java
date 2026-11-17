package com.techmap.roadmap;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techmap.learning.community.AdminCommunityModerationController;
import com.techmap.learning.community.CommunityDtos.ResolveAction;
import com.techmap.learning.community.CommunityModerationService;
import com.techmap.learning.community.CommunityTargetType;
import com.techmap.roadmap.config.security.JwtAuthenticationEntryPoint;
import com.techmap.roadmap.config.security.SecurityConfig;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Only ADMIN reaches post review and report handling; everyone else is turned away before the service runs. */
@WebMvcTest(AdminCommunityModerationController.class)
@Import({SecurityConfig.class, JwtAuthenticationEntryPoint.class})
class AdminCommunityModerationSecurityTest {
    static final String ROOT = "/api/admin/community";
    static final String JSON = "application/json";

    @Autowired MockMvc mvc;
    @MockBean CommunityModerationService service;

    static RequestPostProcessor as(String role) {
        return jwt().jwt(j -> j.subject(role.toLowerCase())).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Test void guestsAreUnauthorized() throws Exception {
        mvc.perform(get(ROOT + "/submissions")).andExpect(status().isUnauthorized());
        mvc.perform(get(ROOT + "/reports")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test void teachersAndStudentsAreForbiddenOnEveryEndpoint() throws Exception {
        for (String role : List.of("TEACHER", "STUDENT")) {
            mvc.perform(get(ROOT + "/submissions").with(as(role))).andExpect(status().isForbidden());
            mvc.perform(get(ROOT + "/reports").with(as(role))).andExpect(status().isForbidden());
            mvc.perform(post(ROOT + "/posts/p1/approve").with(as(role)).contentType(JSON)
                    .content("{\"submittedAt\":\"2026-11-13T09:30:00\"}")).andExpect(status().isForbidden());
            mvc.perform(post(ROOT + "/posts/p1/reject").with(as(role)).contentType(JSON)
                    .content("{\"submittedAt\":\"2026-11-13T09:30:00\",\"reason\":\"No\"}")).andExpect(status().isForbidden());
            mvc.perform(post(ROOT + "/reports/REPLY/r1/resolve").with(as(role)).contentType(JSON)
                    .content("{\"action\":\"HIDE\"}")).andExpect(status().isForbidden());
            mvc.perform(post(ROOT + "/content/REPLY/r1/restore").with(as(role))).andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test void adminsListAndTheRequestBodiesBindToTheService() throws Exception {
        mvc.perform(get(ROOT + "/submissions?page=2&size=5").with(as("ADMIN"))).andExpect(status().isOk());
        verify(service).submissions(2, 5);
        mvc.perform(get(ROOT + "/reports?status=RESOLVED").with(as("ADMIN"))).andExpect(status().isOk());
        verify(service).reportQueue("RESOLVED", 1, 20);
        mvc.perform(post(ROOT + "/posts/p1/approve").with(as("ADMIN")).contentType(JSON)
                .content("{\"submittedAt\":\"2026-11-13T09:30:00.123\"}")).andExpect(status().isOk());
        verify(service).approve("p1", LocalDateTime.of(2026, 11, 13, 9, 30, 0, 123_000_000));
        mvc.perform(post(ROOT + "/posts/p1/reject").with(as("ADMIN")).contentType(JSON)
                .content("{\"submittedAt\":\"2026-11-13T09:30:00.123\",\"reason\":\"Too vague\"}")).andExpect(status().isOk());
        verify(service).reject("p1", LocalDateTime.of(2026, 11, 13, 9, 30, 0, 123_000_000), "Too vague");
        mvc.perform(post(ROOT + "/reports/REPLY/r1/resolve").with(as("ADMIN")).contentType(JSON)
                .content("{\"action\":\"HIDE\",\"note\":\"spam\"}")).andExpect(status().isOk());
        verify(service).resolve(CommunityTargetType.REPLY, "r1", ResolveAction.HIDE, "spam");
        mvc.perform(post(ROOT + "/content/POST/p1/restore").with(as("ADMIN"))).andExpect(status().isOk());
        verify(service).restore(CommunityTargetType.POST, "p1");
    }

    @Test void rejectionWithoutAReasonOrWithABadActionIsA400() throws Exception {
        mvc.perform(post(ROOT + "/posts/p1/reject").with(as("ADMIN")).contentType(JSON)
                .content("{\"submittedAt\":\"2026-11-13T09:30:00\"}")).andExpect(status().isBadRequest());
        mvc.perform(post(ROOT + "/posts/p1/reject").with(as("ADMIN")).contentType(JSON)
                .content("{\"submittedAt\":\"2026-11-13T09:30:00\",\"reason\":\" \"}")).andExpect(status().isBadRequest());
        mvc.perform(post(ROOT + "/reports/REPLY/r1/resolve").with(as("ADMIN")).contentType(JSON)
                .content("{\"action\":\"DELETE\"}")).andExpect(status().isBadRequest());
        mvc.perform(post(ROOT + "/reports/COMMENT/r1/resolve").with(as("ADMIN")).contentType(JSON)
                .content("{\"action\":\"HIDE\"}")).andExpect(status().isBadRequest());
        verify(service, never()).reject(any(), any(), any());
        verify(service, never()).resolve(any(), any(), any(), any());
    }

    @Test void aStaleSubmissionIsReportedAs409WithItsCode() throws Exception {
        Mockito.doThrow(new AppException(ErrorCode.COMMUNITY_SUBMISSION_STALE)).when(service).approve(eq("p1"), any());
        mvc.perform(post(ROOT + "/posts/p1/approve").with(as("ADMIN")).contentType(JSON)
                        .content("{\"submittedAt\":\"2026-11-13T09:30:00\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(ErrorCode.COMMUNITY_SUBMISSION_STALE.getCode()));
    }

    @Test void searchReindexIsAdminOnly() throws Exception {
        mvc.perform(post(ROOT + "/search/reindex")).andExpect(status().isUnauthorized());
        for (String role : List.of("TEACHER", "STUDENT")) {
            mvc.perform(post(ROOT + "/search/reindex").with(as(role))).andExpect(status().isForbidden());
        }
        verify(service, never()).reindexSearch();
        Mockito.when(service.reindexSearch()).thenReturn(new com.techmap.learning.community.CommunityDtos.SearchReindexResult(26));
        mvc.perform(post(ROOT + "/search/reindex").with(as("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.updated").value(26));
        verify(service).reindexSearch();
    }
}
