package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.request.roadmap.CreateRoadMapRequest;
import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapCategory;
import com.techmap.roadmap.mapper.RoadmapMapper;
import com.techmap.roadmap.mapper.RoadmapResourceMapper;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.roadmap.repository.impl.ReactionRepository;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import com.techmap.roadmap.service.PaymentRestClient;
import com.techmap.roadmap.service.StorageRestClient;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RoadmapServiceTest {

    @Mock RoadMapRepository roadMapRepository;
    @Mock RoadmapCategoryRepository roadmapCategoryRepository;
    @Mock RoadmapMapper roadmapMapper;
    @Mock RoadmapResourceMapper roadmapResourceMapper;
    @Mock RoadmapUserNodeStatusRepository nodeStatusRepo;
    @Mock ReactionRepository reactionRepository;
    @Mock NotificationStreamPublisher notificationStreamPublisher;
    @Mock StorageRestClient storageRestClient;
    @Mock PaymentRestClient paymentRestClient;

    @InjectMocks
    RoadmapService roadmapService;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void setUpJwtAuthentication(String userId) {
        var jwt = Jwt.withTokenValue("unit-fake").header("alg", "none").subject(userId).build();
        SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt));
    }

    private CreateRoadMapRequest minimalRequest(String categoryId) {
        return CreateRoadMapRequest.builder().roadmapCategoryId(categoryId).build();
    }

    // Task 5.1: limit exactly reached → ROADMAP_LIMIT_EXCEEDED thrown
    @Test
    void enforceRoadmapLimit_atLimit_throwsLimitExceeded() {
        String ownerId = "user-1";
        setUpJwtAuthentication(ownerId);

        RoadMap mockRoadMap = mock(RoadMap.class);
        RoadmapCategory mockCategory = mock(RoadmapCategory.class);
        CreateRoadMapRequest request = minimalRequest("cat-1");

        when(roadmapMapper.toRoadMap(request)).thenReturn(mockRoadMap);
        when(roadmapCategoryRepository.findByIdAndIsDeletedFalse("cat-1"))
                .thenReturn(Optional.of(mockCategory));
        when(paymentRestClient.getPlanLimits()).thenReturn(new PlanLimitsResponse(3, 50));
        when(roadMapRepository.countByOwnerIdAndIsDeletedFalse(ownerId)).thenReturn(3L);

        assertThatThrownBy(() -> roadmapService.create(request))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ROADMAP_LIMIT_EXCEEDED));

        verify(roadMapRepository, never()).save(any());
    }

    // Task 5.2: unlimited plan (maxRoadmaps=-1) → count is never queried
    @Test
    void enforceRoadmapLimit_unlimitedPlan_skipsCountCheck() {
        String ownerId = "user-2";
        setUpJwtAuthentication(ownerId);

        RoadMap mockRoadMap = new RoadMap();
        RoadmapCategory mockCategory = mock(RoadmapCategory.class);
        CreateRoadMapRequest request = minimalRequest("cat-1");

        when(roadmapMapper.toRoadMap(request)).thenReturn(mockRoadMap);
        when(roadmapCategoryRepository.findByIdAndIsDeletedFalse("cat-1"))
                .thenReturn(Optional.of(mockCategory));
        when(paymentRestClient.getPlanLimits()).thenReturn(new PlanLimitsResponse(-1, 100L << 30));
        when(roadMapRepository.save(any())).thenReturn(mockRoadMap);

        roadmapService.create(request);

        verify(roadMapRepository, never()).countByOwnerIdAndIsDeletedFalse(anyString());
        verify(roadMapRepository).save(any());
    }

    // Task 5.3: under limit → creation succeeds
    @Test
    void enforceRoadmapLimit_underLimit_allowsCreation() {
        String ownerId = "user-3";
        setUpJwtAuthentication(ownerId);

        RoadMap mockRoadMap = new RoadMap();
        RoadmapCategory mockCategory = mock(RoadmapCategory.class);
        CreateRoadMapRequest request = minimalRequest("cat-1");

        when(roadmapMapper.toRoadMap(request)).thenReturn(mockRoadMap);
        when(roadmapCategoryRepository.findByIdAndIsDeletedFalse("cat-1"))
                .thenReturn(Optional.of(mockCategory));
        when(paymentRestClient.getPlanLimits()).thenReturn(new PlanLimitsResponse(3, 50));
        when(roadMapRepository.countByOwnerIdAndIsDeletedFalse(ownerId)).thenReturn(2L);
        when(roadMapRepository.save(any())).thenReturn(mockRoadMap);

        roadmapService.create(request);

        verify(roadMapRepository).save(any());
    }
    @Test
    void paymentUnavailableDoesNotCreateRoadmapOrPublishNotification() {
        setUpJwtAuthentication("user-1");
        var request = minimalRequest("cat-1");
        when(roadmapMapper.toRoadMap(request)).thenReturn(new RoadMap());
        when(roadmapCategoryRepository.findByIdAndIsDeletedFalse("cat-1"))
                .thenReturn(Optional.of(new RoadmapCategory()));
        when(paymentRestClient.getPlanLimits()).thenThrow(new AppException(ErrorCode.PAYMENT_PLAN_LIMITS_UNAVAILABLE));
        assertThatThrownBy(() -> roadmapService.create(request)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_PLAN_LIMITS_UNAVAILABLE));
        verify(roadMapRepository, never()).save(any());
        verifyNoInteractions(notificationStreamPublisher);
    }

    @Test
    void createEndpointReturnsServiceUnavailableInsteadOfUncategorizedBadRequest() throws Exception {
        setUpJwtAuthentication("user-1");
        when(roadmapMapper.toRoadMap(any())).thenReturn(new RoadMap());
        when(roadmapCategoryRepository.findByIdAndIsDeletedFalse("cat-1"))
                .thenReturn(Optional.of(new RoadmapCategory()));
        when(paymentRestClient.getPlanLimits()).thenThrow(new AppException(ErrorCode.PAYMENT_PLAN_LIMITS_UNAVAILABLE));
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                new com.techmap.roadmap.controller.RoadMapController(roadmapService, mock(com.techmap.roadmap.service.impl.RoadmapDuplicationService.class)))
                .setControllerAdvice(new com.techmap.shared.exception.GlobalExceptionHandler()).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/roadmap")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Test roadmap\",\"description\":\"Valid description\",\"roadmapCategoryId\":\"cat-1\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isServiceUnavailable())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code").value(1033));
        verify(roadMapRepository, never()).save(any());
    }

}
