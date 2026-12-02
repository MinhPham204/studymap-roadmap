package com.techmap.roadmap.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.config.aop.aspect.CheckRoadmapAccessAspect;
import com.techmap.roadmap.config.aop.aspect.RequireEditAccessAspect;
import com.techmap.roadmap.config.aop.aspect.RoadmapOwnerAspect;
import com.techmap.roadmap.config.security.JwtAuthenticationEntryPoint;
import com.techmap.roadmap.config.security.SecurityConfig;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.service.impl.VideoQuizGateService;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapActivityCreationService;
import com.techmap.roadmap.service.impl.RoadmapDraftService;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.roadmap.service.impl.RoadmapDuplicationService;
import com.techmap.roadmap.service.IRoadMapService;
import com.techmap.shared.exception.GlobalExceptionHandler;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import java.util.List;
import java.util.Optional;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringJUnitConfig(RoadmapPublishApiPermissionTest.Config.class)
@WebAppConfiguration
class RoadmapPublishApiPermissionTest {
    @Configuration @EnableWebMvc @EnableAspectJAutoProxy
    @org.springframework.context.annotation.Import({RoadMapController.class, RoadmapDraftController.class, RoadmapVersionController.class,
            VideoQuizGateController.class, RequireEditAccessAspect.class, CheckRoadmapAccessAspect.class, RoadmapOwnerAspect.class,
            SecurityConfig.class, JwtAuthenticationEntryPoint.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean RoadMapRepository roadMapRepository() { return mock(RoadMapRepository.class); }
        @Bean RoadmapDraftService draftService() { return mock(RoadmapDraftService.class); }
        @Bean RoadmapVersionService versionService() { return mock(RoadmapVersionService.class); }
        @Bean RoadmapActivityCreationService activityCreationService() { return mock(RoadmapActivityCreationService.class); }
        @Bean IRoadMapService roadmapService() { return mock(IRoadMapService.class); }
        @Bean RoadmapDuplicationService roadmapDuplicationService() { return mock(RoadmapDuplicationService.class); }
        @Bean VideoQuizGateService videoQuizGateService() { return mock(VideoQuizGateService.class); }
        @Bean ObjectMapper objectMapper() { return new ObjectMapper().findAndRegisterModules(); }
    }
    @Autowired WebApplicationContext context;
    @Autowired RoadMapRepository roadmaps;
    @Autowired RoadmapDraftService drafts;
    @Autowired RoadmapVersionService versions;
    @Autowired IRoadMapService roadmapService;
    @Autowired VideoQuizGateService videoGates;
    MockMvc mvc;
    @BeforeEach void setup() {
        reset(roadmaps, drafts, versions, roadmapService, videoGates);
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
        RoadMap roadmap = RoadMap.builder().ownerId("teacher").permissions(List.of(
                RoadMapAccessPermission.builder().userId("editor").permission(ERoadMapPermission.EDIT).build())).build();
        roadmap.setId("r1");
        when(roadmaps.findById("r1")).thenReturn(Optional.of(roadmap));
        when(roadmaps.findByOwnerIdAndIdAndIsDeletedFalse("teacher", "r1")).thenReturn(Optional.of(roadmap));
    }
    private static final String PUBLISH = "{\"publishRequestId\":\"request-1\"}";
    private static final String PATCH_PUBLISHED = "{\"requestId\":\"request-1\",\"expectedPublishEventId\":\"event-1\","
            + "\"logicalActivityId\":\"activity\",\"expectedAssetId\":\"quiz-1\",\"assetType\":\"QUIZ\",\"newAssetId\":\"quiz-2\"}";
    private static final String VIDEO_GATE = "{\"requiredVideoResourceIds\":[\"video\"]}";
    /** Every request that changes, or previews a change to, the Published roadmap. */
    private List<MockHttpServletRequestBuilder> publishedChanges() {
        return List.of(
                post("/api/roadmap/r1/publish").contentType("application/json").content(PUBLISH),
                get("/api/roadmap/r1/publish-conflicts"),
                get("/api/roadmap/r1/publish-placement-impacts"),
                patch("/api/roadmap/r1/published/attachments/activity").contentType("application/json").content(PATCH_PUBLISHED),
                put("/api/roadmap/r1/published/attachments/activity/video-gate").contentType("application/json").content(VIDEO_GATE));
    }
    @Test void ownerCanChangeThePublishedRoadmap() throws Exception {
        for (var request : publishedChanges()) {
            mvc.perform(request.with(as("teacher", "TEACHER"))).andExpect(status().isOk());
        }
        verify(versions).publishCurrent(eq("r1"), eq("request-1"), eq("teacher"), any(), any());
        verify(versions).getAttachmentConflicts("r1");
        verify(versions).previewPlacementImpacts("r1");
        verify(versions).replaceCurrentActivity(eq("r1"), any(), eq("teacher"));
        verify(videoGates).configurePublished("r1", "activity", List.of("video"));
    }
    @Test void sharedEditorCannotChangeThePublishedRoadmap() throws Exception {
        for (var request : publishedChanges()) {
            mvc.perform(request.with(as("editor", "TEACHER"))).andExpect(status().isForbidden());
        }
        verifyNoInteractions(versions, videoGates);
    }
    @Test void strangerCannotChangeThePublishedRoadmap() throws Exception {
        for (var request : publishedChanges()) {
            mvc.perform(request.with(as("stranger", "TEACHER"))).andExpect(status().isForbidden());
        }
        verifyNoInteractions(versions, videoGates);
    }
    @Test void sharedEditorKeepsDraftAccessAndPublishedRead() throws Exception {
        mvc.perform(get("/api/roadmap/r1/draft").with(as("editor", "TEACHER"))).andExpect(status().isOk());
        mvc.perform(get("/api/roadmap/r1/published").with(as("editor", "TEACHER"))).andExpect(status().isOk());
        mvc.perform(put("/api/roadmap/r1/draft/attachments/activity/video-gate").with(as("editor", "TEACHER"))
                .contentType("application/json").content(VIDEO_GATE)).andExpect(status().isOk());
        verify(drafts).getOrInitialize("r1");
        verify(versions).getCurrent("r1");
        verify(videoGates).configureDraft("r1", "activity", List.of("video"));
    }
    @Test void classVideoGateStaysWithTheClassTeacherCheck() throws Exception {
        // The class owner rule is enforced by the service, so roadmap ownership must not gate this route.
        mvc.perform(put("/api/classes/c1/allocations/a1/activities/p1/video-gate").with(as("editor", "TEACHER"))
                .contentType("application/json").content(VIDEO_GATE)).andExpect(status().isOk());
        verify(videoGates).configurePlacement("c1", "a1", "p1", List.of("video"), "editor");
        verifyNoInteractions(roadmaps);
    }
    private org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor as(String id, String role) {
        return jwt().jwt(j -> j.subject(id)).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
    @Test void onlyTeacherCanCreateRoadmap() throws Exception {
        String payload = "{\"name\":\"Example\",\"description\":\"Example description\",\"roadmapCategoryId\":\"cat-1\"}";
        mvc.perform(post("/api/roadmap").with(as("student", "STUDENT"))
                .contentType("application/json").content(payload)).andExpect(status().isForbidden());
        verifyNoInteractions(roadmapService);
        mvc.perform(post("/api/roadmap").with(as("teacher", "TEACHER"))
                .contentType("application/json").content(payload)).andExpect(status().isOk());
        verify(roadmapService).create(any());
    }
    @Test void ownerCanReadDraftAndPublishedAndPublish() throws Exception {
        mvc.perform(get("/api/roadmap/r1/draft").with(as("teacher", "TEACHER"))).andExpect(status().isOk());
        mvc.perform(get("/api/roadmap/r1/published").with(as("teacher", "TEACHER"))).andExpect(status().isOk());
        mvc.perform(post("/api/roadmap/r1/publish").with(as("teacher", "TEACHER"))
                .contentType("application/json").content("{\"publishRequestId\":\"request-1\"}"))
                .andExpect(status().isOk());
        verify(drafts).getOrInitialize("r1");
        verify(versions).getCurrent("r1");
    }
    @Test void strangerCannotReadOrPublish() throws Exception {
        mvc.perform(get("/api/roadmap/r1/draft").with(as("stranger", "TEACHER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/roadmap/r1/published").with(as("stranger", "TEACHER"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/roadmap/r1/publish").with(as("stranger", "TEACHER"))
                .contentType("application/json").content("{\"publishRequestId\":\"request-1\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(drafts, versions);
    }
    @Test void missingRoadmapAndInvalidPublishPayloadHaveErrorEnvelope() throws Exception {
        mvc.perform(get("/api/roadmap/missing/draft").with(as("teacher", "TEACHER")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").exists());
        mvc.perform(post("/api/roadmap/r1/publish").with(as("teacher", "TEACHER"))
                .contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").exists());
        verifyNoInteractions(drafts, versions);
    }
    @Test void legacyVersionReadRejectsUnknownOrWrongRoadmapVersion() throws Exception {
        when(versions.getVersion("r1", "wrong-version"))
                .thenThrow(new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND));
        mvc.perform(get("/api/roadmap/r1/versions/wrong-version").with(as("teacher", "TEACHER")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(1039));
        mvc.perform(get("/api/roadmap/r1/versions/wrong-version").with(as("stranger", "TEACHER")))
                .andExpect(status().isForbidden());
        verify(versions).getVersion("r1", "wrong-version");
    }
}
