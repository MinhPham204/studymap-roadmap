package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.request.roadmap.CreateRoadMapRequest;
import com.techmap.roadmap.dto.request.roadmap.AIGeneratedRoadmapImportRequest;
import com.techmap.roadmap.dto.request.roadmap.AINodeImportRequest;
import com.techmap.roadmap.dto.request.roadmap.RoadmapInfoRequest;
import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import com.techmap.roadmap.dto.response.roadmap.NodeResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapDetailResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.config.aop.context.RoadmapContext;
import com.techmap.roadmap.entity.RoadmapCategory;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.mapper.RoadmapMapper;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.mockito.ArgumentCaptor;

import java.util.Optional;
import java.util.List;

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
    @Mock RoadmapVersionService roadmapVersionService;
    @Mock RoadmapUserNodeStatusRepository nodeStatusRepo;
    @Mock ReactionRepository reactionRepository;
    @Mock NotificationStreamPublisher notificationStreamPublisher;
    @Mock StorageRestClient storageRestClient;
    @Mock PaymentRestClient paymentRestClient;
    @Mock MongoTemplate mongoTemplate;
    @Mock RoadmapCatalogEnricher roadmapCatalogEnricher;
    @Mock com.techmap.classes.ClassRoadmapAllocationService classRoadmapAllocationService;

    @InjectMocks
    RoadmapService roadmapService;

    @BeforeEach
    void initializeSynchronization() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @Test
    void sharedPaginationCountsRoadmapsWithoutLosingDirectSharesOrSplittingAllocations() {
        setUpJwtAuthentication("learner");
        var direct = new RoadMap();
        direct.setId("direct");
        var directResponse = com.techmap.roadmap.dto.response.roadmap.RoadmapResponse.builder().id("direct").build();
        when(roadmapMapper.toRoadmapResponse(direct)).thenReturn(directResponse);
        when(reactionRepository.countActiveReactionsByRoadmapIdsAndContent(any(), any())).thenReturn(List.of());
        when(roadMapRepository.findSharedRoadmaps("learner", org.springframework.data.domain.Pageable.unpaged()))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(direct)));
        when(classRoadmapAllocationService.listSharedRoadmaps("learner", null, null))
                .thenAnswer(call -> List.of(classRow("same-roadmap", "a1"), classRow("same-roadmap", "a2")));

        var pageOne = roadmapService.getAccessibleRoadmaps(1, 1, null, null, null);
        var pageTwo = roadmapService.getAccessibleRoadmaps(2, 1, null, null, null);

        assertThat(pageOne.getTotalElements()).isEqualTo(2);
        assertThat(pageOne.getTotalPages()).isEqualTo(2);
        assertThat(pageOne.getData()).containsExactly(directResponse);
        assertThat(pageTwo.getData()).singleElement().satisfies(item -> assertThat(item.getSources())
                .extracting(com.techmap.roadmap.dto.response.roadmap.RoadmapSourceResponse::getAllocationId)
                .containsExactly("a1", "a2"));
    }

    private static com.techmap.roadmap.dto.response.roadmap.RoadmapResponse classRow(String roadmapId, String allocationId) {
        return com.techmap.roadmap.dto.response.roadmap.RoadmapResponse.builder().id(roadmapId).allocationId(allocationId)
                .sources(List.of(com.techmap.roadmap.dto.response.roadmap.RoadmapSourceResponse.builder()
                        .kind(com.techmap.roadmap.dto.response.roadmap.RoadmapSourceResponse.Kind.CLASS)
                        .allocationId(allocationId).build()))
                .build();
    }

    @Test
    void publicRoadmapReturnsCurrentPublishedGraphInsteadOfLegacyRoadmapGraph() {
        var legacyRoadmap = new RoadMap();
        legacyRoadmap.setId("r1");
        var metadata = RoadmapDetailResponse.builder().id("r1").name("Legacy draft name").build();
        var publishedResource = ResourceNode.builder().resourceId("res-1").title("Published lesson").build();
        var publishedNode = Node.builder().nodeId("n1").resources(List.of(publishedResource)).build();
        var published = RoadmapPublishedResponse.builder()
                .roadmapId("r1").name("Published name").description("Published description")
                .nodes(List.of(publishedNode)).edges(List.of()).build();
        var publishedNodeResponse = NodeResponse.builder().nodeId("n1")
                .resources(List.of(publishedResource)).build();
        when(roadMapRepository.findByIdAndScopeAndIsDeletedFalse("r1", com.techmap.roadmap.enums.EAccessStatusRoadmap.PUBLIC))
                .thenReturn(Optional.of(legacyRoadmap));
        when(roadmapMapper.toRoadmapDetailResponse(legacyRoadmap)).thenReturn(metadata);
        when(reactionRepository.countActiveReactionsByRoadmapIdsAndContent(any(), any()))
                .thenReturn(List.of());
        when(roadmapVersionService.getCurrent("r1")).thenReturn(published);
        when(roadmapMapper.toNodeResponseList(published.nodes())).thenReturn(List.of(publishedNodeResponse));

        var result = roadmapService.getPublicRoadmapById("r1");

        assertThat(result.getName()).isEqualTo("Published name");
        assertThat(result.getNodes()).containsExactly(publishedNodeResponse);
        assertThat(result.getNodes().get(0).getResources()).containsExactly(publishedResource);
        verify(roadmapMapper).toNodeResponseList(published.nodes());
    }

    @AfterEach
    void clearSecurityContext() {
        TransactionSynchronizationManager.clearSynchronization();
        SecurityContextHolder.clearContext();
        RoadmapContext.clear();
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
        when(paymentRestClient.getPlanLimits()).thenReturn(new PlanLimitsResponse(-1, 100));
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
    void paidPeriodCountsOnlyRoadmapsCreatedInThatPeriodAndTagsNewRoadmap() {
        String ownerId = "user-period";
        setUpJwtAuthentication(ownerId);
        RoadMap roadmap = new RoadMap();
        RoadmapCategory category = mock(RoadmapCategory.class);
        CreateRoadMapRequest request = minimalRequest("cat-1");
        when(roadmapMapper.toRoadMap(request)).thenReturn(roadmap);
        when(roadmapCategoryRepository.findByIdAndIsDeletedFalse("cat-1")).thenReturn(Optional.of(category));
        when(paymentRestClient.getPlanLimits()).thenReturn(new PlanLimitsResponse(2, 5, "period-42"));
        when(roadMapRepository.countByOwnerIdAndCreationPeriodId(ownerId, "period-42")).thenReturn(1L);
        when(roadMapRepository.save(any())).thenReturn(roadmap);

        roadmapService.create(request);

        assertThat(roadmap.getCreationPeriodId()).isEqualTo("period-42");
        verify(roadMapRepository).countByOwnerIdAndCreationPeriodId(ownerId, "period-42");
        verify(roadMapRepository, never()).countByOwnerIdAndIsDeletedFalse(ownerId);
        verify(paymentRestClient).reserveRoadmapCreation(eq(ownerId), eq("period-42"), anyString());
        verify(paymentRestClient).commitRoadmapCreation(eq(ownerId), eq("period-42"), anyString());
    }

    @Test
    void paidPeriodLimitRejectsNewRoadmapWithoutReservingOrSaving() {
        String ownerId = "user-period-limit";
        setUpJwtAuthentication(ownerId);
        CreateRoadMapRequest request = minimalRequest("cat-1");
        when(roadmapMapper.toRoadMap(request)).thenReturn(new RoadMap());
        when(roadmapCategoryRepository.findByIdAndIsDeletedFalse("cat-1"))
                .thenReturn(Optional.of(new RoadmapCategory()));
        when(paymentRestClient.getPlanLimits()).thenReturn(new PlanLimitsResponse(2, 5, "period-42"));
        when(roadMapRepository.countByOwnerIdAndCreationPeriodId(ownerId, "period-42")).thenReturn(2L);

        assertThatThrownBy(() -> roadmapService.create(request))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.ROADMAP_LIMIT_EXCEEDED));

        verify(roadMapRepository, never()).save(any());
        verify(paymentRestClient, never()).reserveRoadmapCreation(anyString(), anyString(), anyString());
    }

    @Test
    void editingAnExistingRoadmapDoesNotConsumeCreationQuota() {
        RoadMap existing = new RoadMap();
        existing.setId("old-roadmap");
        existing.setName("Before");
        RoadmapContext.setRoadmap(existing);
        when(roadmapCategoryRepository.findByIdAndIsDeletedFalse("cat-1"))
                .thenReturn(Optional.of(new RoadmapCategory()));
        when(roadMapRepository.save(existing)).thenReturn(existing);

        assertThat(roadmapService.updateInfomationOfRoadmap("old-roadmap",
                RoadmapInfoRequest.builder().name("After").roadmapCategoryId("cat-1").build())).isTrue();

        assertThat(existing.getName()).isEqualTo("After");
        verifyNoInteractions(paymentRestClient);
    }

    @Test
    void deletingAnExistingRoadmapDoesNotRefundItsCreationQuota() {
        RoadMap existing = new RoadMap();
        existing.setId("old-roadmap");
        existing.setOwnerId("user-1");
        existing.setCreationPeriodId("period-42");
        existing.setResources(List.of());
        RoadmapContext.setRoadmap(existing);

        assertThat(roadmapService.deleteRoadMap("old-roadmap")).isTrue();

        verify(roadMapRepository).softDelete(existing);
        verifyNoInteractions(paymentRestClient);
    }
    @Test
    void createInitializesPublishedAndDraftWithMatchingBaseline() {
        setUpJwtAuthentication("owner");
        RoadMap roadmap = RoadMap.builder().name("New roadmap").description("Description").build();
        roadmap.setId("roadmap-1");
        RoadmapCategory category = RoadmapCategory.builder().name("Category").description("Details").build();
        category.setId("cat-1");
        CreateRoadMapRequest request = minimalRequest("cat-1");
        when(roadmapMapper.toRoadMap(request)).thenReturn(roadmap);
        when(roadmapCategoryRepository.findByIdAndIsDeletedFalse("cat-1")).thenReturn(Optional.of(category));
        when(paymentRestClient.getPlanLimits()).thenReturn(new PlanLimitsResponse(-1, -1));
        when(roadMapRepository.save(any())).thenReturn(roadmap);

        assertThat(roadmapService.create(request).getId()).isEqualTo("roadmap-1");
        ArgumentCaptor<RoadmapPublishedCurrent> published = ArgumentCaptor.forClass(RoadmapPublishedCurrent.class);
        ArgumentCaptor<RoadmapDraft> draft = ArgumentCaptor.forClass(RoadmapDraft.class);
        verify(mongoTemplate).insert(published.capture());
        verify(mongoTemplate).insert(draft.capture());
        assertThat(published.getValue().getRoadmapId()).isEqualTo("roadmap-1");
        assertThat(published.getValue().getPublishEventId()).isNotBlank();
        assertThat(published.getValue().getNodes()).isEmpty();
        assertThat(published.getValue().getOutboxEntries()).singleElement().satisfies(marker -> {
            assertThat(marker.getId()).isNull();
            assertThat(marker.getEventType()).isEqualTo("INITIAL_BASELINE");
            assertThat(marker.getPublishedEventId()).isEqualTo(published.getValue().getPublishEventId());
        });
        assertThat(draft.getValue().getRoadmapId()).isEqualTo("roadmap-1");
        assertThat(draft.getValue().getBasePublishEventId()).isEqualTo(published.getValue().getPublishEventId());
        assertThat(draft.getValue().getCategory().getId()).isEqualTo("cat-1");
    }

    @Test
    void aiImportReleasesReservedQuotaWhenDraftSnapshotInsertFails() {
        String ownerId = "owner-ai-import";
        setUpJwtAuthentication(ownerId);
        String periodId = "period-ai-import";
        when(paymentRestClient.getPlanLimits()).thenReturn(new PlanLimitsResponse(5, 10, periodId));
        when(roadMapRepository.countByOwnerIdAndCreationPeriodId(ownerId, periodId)).thenReturn(0L);
        when(roadMapRepository.save(any())).thenAnswer(invocation -> {
            RoadMap roadmap = invocation.getArgument(0);
            roadmap.setId("roadmap-ai-import-failure");
            return roadmap;
        });
        lenient().doThrow(new DuplicateKeyException("simulated Draft insert failure"))
                .when(mongoTemplate).insert(any(RoadmapDraft.class));

        var request = AIGeneratedRoadmapImportRequest.builder()
                .name("AI roadmap")
                .description("Generated roadmap")
                .nodes(List.of(AINodeImportRequest.builder().nodeId("node-1").label("First node")
                        .content("Content").style(java.util.Map.of()).build()))
                .edges(List.of())
                .build();

        assertThatThrownBy(() -> roadmapService.createFromAiGenerated(request))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessage("simulated Draft insert failure");

        verify(mongoTemplate).insert(any(RoadmapPublishedCurrent.class));
        verify(mongoTemplate).insert(any(RoadmapDraft.class));
        var operationId = ArgumentCaptor.forClass(String.class);
        verify(paymentRestClient).reserveRoadmapCreation(eq(ownerId), eq(periodId), operationId.capture());
        verify(paymentRestClient).releaseRoadmapCreation(eq(ownerId), eq(periodId), eq(operationId.getValue()));
        verify(paymentRestClient, never()).commitRoadmapCreation(anyString(), anyString(), anyString());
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
