package com.techmap.classes;

import com.techmap.roadmap.config.security.JwtAuthenticationEntryPoint;
import com.techmap.roadmap.config.security.SecurityConfig;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringJUnitConfig(ClassControllerTest.Config.class)
@WebAppConfiguration
class ClassControllerTest {
    @Configuration
    @EnableWebMvc
    @Import({ClassController.class, SecurityConfig.class, JwtAuthenticationEntryPoint.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean ClassService classService() { return mock(ClassService.class); }
        @Bean ClassesDashboardService classesDashboardService() { return mock(ClassesDashboardService.class); }
        @Bean ClassLearningProgressService classLearningProgressService() { return mock(ClassLearningProgressService.class); }
        @Bean StudentClassLeaderboardService studentClassLeaderboardService() { return mock(StudentClassLeaderboardService.class); }
        @Bean com.fasterxml.jackson.databind.ObjectMapper objectMapper() {
            return new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired ClassService service;
    @Autowired ClassLearningProgressService learningProgress;
    MockMvc mvc;

    @BeforeEach void setup() {
        reset(service, learningProgress);
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    private org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor as(String role) {
        return jwt().jwt(j -> j.subject("caller").claim("name", "Caller Name"))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Test void unauthenticatedRequestsAreRejected() throws Exception {
        mvc.perform(get("/api/classes")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test void studentsCannotCreateEditOrRemoveOthers() throws Exception {
        mvc.perform(post("/api/classes").with(as("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Java\"}")).andExpect(status().isForbidden());
        mvc.perform(put("/api/classes/c1").with(as("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Java\"}")).andExpect(status().isForbidden());
        mvc.perform(delete("/api/classes/c1/students/s1").with(as("STUDENT")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test void classLearningProgressIsTeacherOnlyAndPassesAllocationFilters() throws Exception {
        mvc.perform(get("/api/classes/c1/learning-progress").with(as("STUDENT")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(learningProgress);

        when(learningProgress.get(eq("c1"), eq("a1"), eq("Learner"), eq("IN_PROGRESS"), eq(true), eq(1), eq(10), eq("caller")))
                .thenReturn(new ClassLearningProgressDtos.LearningProgressResponse("c1", Instant.EPOCH,
                        new ClassLearningProgressDtos.ProgressSummary(0, 1, "AVAILABLE"), java.util.List.of(), null, 1, 10, 0));
        mvc.perform(get("/api/classes/c1/learning-progress").with(as("TEACHER"))
                        .queryParam("allocationId", "a1").queryParam("q", "Learner")
                        .queryParam("learningStatus", "IN_PROGRESS").queryParam("overdue", "true")
                        .queryParam("page", "1").queryParam("size", "10"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.classId").value("c1"));
        verify(learningProgress).get("c1", "a1", "Learner", "IN_PROGRESS", true, 1, 10, "caller");
    }

    @Test void teachersCannotUseStudentEnrollmentEndpoints() throws Exception {
        mvc.perform(post("/api/classes/join").with(as("TEACHER")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"abc\"}")).andExpect(status().isForbidden());
        mvc.perform(delete("/api/classes/c1/membership").with(as("TEACHER")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test void unrecognizedRoleCannotReadClasses() throws Exception {
        mvc.perform(get("/api/classes").with(as("OTHER"))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test void createUsesJwtIdentityInsteadOfSubmittedOwner() throws Exception {
        mvc.perform(post("/api/classes").with(as("TEACHER")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Java\",\"ownerId\":\"victim\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value(1000));
        verify(service).create(any(), eq("caller"));
    }

    @Test void validationRejectsBlankName() throws Exception {
        mvc.perform(post("/api/classes").with(as("TEACHER")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test void ownershipFailureKeepsForbiddenStatusAndEnvelope() throws Exception {
        when(service.detail("private", "caller")).thenThrow(new AppException(ErrorCode.FORBIDDEN));
        mvc.perform(get("/api/classes/private").with(as("TEACHER")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1009));
    }

    @Test void unknownInvitationReturnsNotFoundEnvelope() throws Exception {
        when(service.preview(anyString(), eq("caller")))
                .thenThrow(new AppException(ErrorCode.CLASS_INVITATION_NOT_FOUND));
        mvc.perform(post("/api/classes/invitations/preview").with(as("STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"invalid\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(ErrorCode.CLASS_INVITATION_NOT_FOUND.getCode()));
    }

    @Test void joinUsesJwtStudentIdentityAndName() throws Exception {
        mvc.perform(post("/api/classes/join").with(as("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"invitation\",\"userId\":\"victim\"}"))
                .andExpect(status().isOk());
        verify(service).join("invitation", "caller", "Caller Name");
    }
}
