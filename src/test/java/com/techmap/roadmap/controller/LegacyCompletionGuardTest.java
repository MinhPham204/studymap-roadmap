package com.techmap.roadmap.controller;

import com.techmap.roadmap.config.security.JwtAuthenticationEntryPoint;
import com.techmap.roadmap.config.security.SecurityConfig;
import com.techmap.roadmap.dto.request.roadmap.NodeTrackingUpdateRequest;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.mapper.RoadmapMapper;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import com.techmap.roadmap.service.impl.NodeProgressTrackingService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringJUnitConfig(LegacyCompletionGuardTest.Config.class)
@WebAppConfiguration
class LegacyCompletionGuardTest {
    @Configuration @EnableWebMvc
    @Import({RoadmapProgressTrackingController.class, NodeProgressTrackingService.class, SecurityConfig.class,
            JwtAuthenticationEntryPoint.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean RoadmapUserNodeStatusRepository repository() { return mock(RoadmapUserNodeStatusRepository.class); }
        @Bean com.techmap.classes.ClassRoadmapAllocationService allocations() { return mock(com.techmap.classes.ClassRoadmapAllocationService.class); }
        @Bean RoadmapMapper mapper() { return mock(RoadmapMapper.class); }
        @Bean com.fasterxml.jackson.databind.ObjectMapper objectMapper() { return new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules(); }
    }
    @Autowired WebApplicationContext context;
    @Autowired RoadmapUserNodeStatusRepository repository;
    @Autowired RoadmapMapper mapper;
    @Autowired NodeProgressTrackingService service;
    MockMvc mvc;
    private static final String BASE = "/api/roadmap-tracking-progress";
    @BeforeEach void setup() {
        reset(repository, mapper);
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }
    private org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor as(String role) {
        return jwt().jwt(j -> j.subject("caller")).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
    @Test void bulkCompletionIsGoneForEveryAuthenticatedRoleAndIdWithoutDatabaseCalls() throws Exception {
        for (String role : new String[] {"STUDENT", "TEACHER", "ADMIN"}) {
            for (String id : new String[] {"owned-roadmap", "private-roadmap", "missing-roadmap"}) {
                mvc.perform(post(BASE + "/done/" + id).with(as(role))).andExpect(status().isGone())
                        .andExpect(jsonPath("$.code").value(1036))
                        .andExpect(jsonPath("$.message").value("Bulk completion is no longer supported. Completion requires learning evidence."));
            }
        }
        verifyNoInteractions(repository, mapper);
    }
    @Test void unauthenticatedBulkAndIndividualCompletionRequireLogin() throws Exception {
        mvc.perform(post(BASE + "/done/r1")).andExpect(status().isUnauthorized());
        mvc.perform(patch(BASE + "/r1").contentType(MediaType.APPLICATION_JSON).content("{\"nodeId\":\"n1\",\"status\":\"DONE\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(repository, mapper);
    }
    @Test void loopingIndividualDoneCannotReplaceBulkCompletion() throws Exception {
        for (String role : new String[] {"STUDENT", "TEACHER", "ADMIN"}) {
            for (String node : new String[] {"n1", "n2", "n3"}) {
                mvc.perform(patch(BASE + "/r1").with(as(role)).contentType(MediaType.APPLICATION_JSON)
                                .content("{\"nodeId\":\"" + node + "\",\"status\":\"DONE\"}"))
                        .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1037));
            }
        }
        verifyNoInteractions(repository, mapper);
    }
    @Test void directServiceCallsCannotBypassTheControllerGuard() {
        assertThatThrownBy(() -> service.markAllDone("r1", "caller")).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.BULK_COMPLETION_RETIRED));
        var request = new NodeTrackingUpdateRequest(); request.setNodeId("n1"); request.setStatus(ENodeStatus.DONE);
        assertThatThrownBy(() -> service.updateTracking("r1", "caller", request)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMPLETION_EVIDENCE_REQUIRED));
        verifyNoInteractions(repository, mapper);
    }
    @Test void malformedRequestsAreRejectedBeforePersistence() throws Exception {
        for (String json : new String[] {"{}", "{\"nodeId\":\" \",\"status\":\"PENDING\"}",
                "{\"nodeId\":\"n1\"}", "{\"nodeId\":\"n1\",\"status\":\"INVALID\"}"}) {
            mvc.perform(patch(BASE + "/r1").with(as("STUDENT")).contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest());
        }
        assertThatThrownBy(() -> service.updateTracking("r1", "caller", null)).isInstanceOf(AppException.class);
        assertThatThrownBy(() -> service.updateTracking("r1", "caller", new NodeTrackingUpdateRequest())).isInstanceOf(AppException.class);
        verifyNoInteractions(repository, mapper);
    }
    @Test void nonCompletionStatusesStillPersistForAuthenticatedIdentity() throws Exception {
        for (String value : new String[] {"PENDING", "IN_PROGRESS", "SKIP"}) {
            mvc.perform(patch(BASE + "/r1").with(as("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"nodeId\":\"n1\",\"status\":\"" + value + "\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        }
        var captured = org.mockito.ArgumentCaptor.forClass(NodeProgressTracking.class);
        verify(repository, times(3)).save(captured.capture());
        assertThat(captured.getAllValues()).extracting(NodeProgressTracking::getTrackingStatus)
                .containsExactly(ENodeStatus.PENDING, ENodeStatus.IN_PROGRESS, ENodeStatus.SKIP);
        assertThat(captured.getAllValues()).allSatisfy(p -> assertThat(p.getUserId()).isEqualTo("caller"));
    }
    @Test void progressReadsRemainAvailableWithoutWrites() throws Exception {
        when(repository.findAllByUserIdAndRoadmapIdAndAllocationIdIsNull("caller", "r1")).thenReturn(List.of());
        mvc.perform(get(BASE + "/r1").with(as("STUDENT"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.roadmapId").value("r1"));
        verify(repository).findAllByUserIdAndRoadmapIdAndAllocationIdIsNull("caller", "r1");
        verifyNoMoreInteractions(repository);
    }
    @Test void resetStillSetsExistingRecordsToPending() throws Exception {
        var record = NodeProgressTracking.builder().userId("caller").roadmapId("r1").nodeId("n1").trackingStatus(ENodeStatus.DONE).build();
        when(repository.findAllByUserIdAndRoadmapIdAndAllocationIdIsNull("caller", "r1")).thenReturn(List.of(record));
        mvc.perform(post(BASE + "/reset/r1").with(as("STUDENT"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(true));
        assertThat(record.getTrackingStatus()).isEqualTo(ENodeStatus.PENDING);
        verify(repository).saveAll(List.of(record));
    }
}
