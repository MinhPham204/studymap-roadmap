package com.techmap.roadmap.service.impl;

import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.entity.ResourceStudyEvent;
import com.techmap.roadmap.entity.ResourceStudySession;
import com.techmap.roadmap.entity.ResourceStudyState;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.RoadmapPublishedVersion;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.AppException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ResourceStudyServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final RoadMapRepository roadmaps = mock(RoadMapRepository.class);
    private final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-07T00:00:00Z"), ZoneOffset.UTC);
    private final com.techmap.roadmap.grpc.client.IStorageGrpcClient storage =
            mock(com.techmap.roadmap.grpc.client.IStorageGrpcClient.class);
    private final ResourceStudyService service = new ResourceStudyService(mongo, roadmaps, allocations, storage, clock);

    @BeforeEach
    void published() {
        RoadMap roadmap = RoadMap.builder().scope(EAccessStatusRoadmap.PUBLIC).build();
        roadmap.setId("roadmap");
        when(roadmaps.findById("roadmap")).thenReturn(Optional.of(roadmap));
        when(mongo.findById("roadmap", RoadmapPublishedCurrent.class)).thenReturn(RoadmapPublishedCurrent.builder()
                .roadmapId("roadmap")
                .nodes(List.of(Node.builder().nodeId("node").content("<p>Lesson</p>")
                        .resources(List.of(ResourceNode.builder().resourceId("pdf").fileId("file-one")
                                .kind("PDF").title("Lesson PDF").build(),
                                ResourceNode.builder().resourceId("docx").fileId("file-docx")
                                        .kind("DOCX").title("Worksheet").build()))
                        .build())).build());
    }

    @Test
    void pdfPageRuleUsesNineZonesFiveSecondsAndCeilingNinetyPercent() {
        assertThat(ResourceStudyService.requiredPdfPages(1)).isEqualTo(1);
        assertThat(ResourceStudyService.requiredPdfPages(10)).isEqualTo(9);
        assertThat(ResourceStudyService.requiredPdfPages(100)).isEqualTo(90);
        assertThat(ResourceStudyService.requiredPdfPages(132)).isEqualTo(119);
        assertThat(ResourceStudyService.isValidPdfPage(0b111111111, 4999)).isFalse();
        assertThat(ResourceStudyService.isValidPdfPage(0b011111111, 5000)).isFalse();
        assertThat(ResourceStudyService.isValidPdfPage(0b111111111, 5000)).isTrue();
    }

    @Test
    void nodeContentEvidenceIsReadOnlyAndReturnsServerManifest() {
        var evidence = service.get("roadmap", "node", ResourceStudyService.NODE_CONTENT, null, "student");

        assertThat(evidence.contentManifest()).hasSize(1);
        assertThat(evidence.contentManifest().getFirst().type()).isEqualTo("paragraph");
        assertThat(evidence.contentTotalWeightMillis()).isEqualTo(3_000);
        assertThat(evidence.openedAt()).isNull();
        assertThat(evidence.sessionId()).isNull();
        verify(mongo, never()).findAndModify(any(), any(), any(), eq(ResourceStudyState.class));
        verify(mongo, never()).updateFirst(any(), any(), eq(ResourceStudyState.class));
        verify(mongo, never()).upsert(any(), any(), eq(ResourceStudyState.class));
        verify(mongo, never()).insert(any(ResourceStudySession.class));
        verify(mongo, never()).insert(any(ResourceStudyEvent.class));
    }

    @Test
    void confirmingLearningContentPersistsCurrentRevisionAndAllocationIdentity() {
        var persisted = new ResourceStudyState();
        persisted.setUserId("student");
        persisted.setAllocationId("allocation-one");
        persisted.setRoadmapId("roadmap");
        persisted.setNodeId("node");
        persisted.setResourceId(ResourceStudyService.NODE_CONTENT);
        persisted.setContentRevision(ResourceStudyService.contentRevisionFor(
                ResourceStudyService.NODE_CONTENT, "CONTENT", "<p>Lesson</p>"));
        persisted.setCompletedAt(clock.instant());
        persisted.setCompletionEvidenceType("SELF_CONFIRMED");

        java.util.concurrent.atomic.AtomicInteger stateReads = new java.util.concurrent.atomic.AtomicInteger();
        when(mongo.findById(anyString(), eq(ResourceStudyState.class))).thenAnswer(invocation ->
                stateReads.incrementAndGet() == 1 ? null : persisted);
        when(mongo.updateFirst(any(org.springframework.data.mongodb.core.query.Query.class),
                any(org.springframework.data.mongodb.core.query.Update.class), eq(ResourceStudyState.class)))
                .thenReturn(com.mongodb.client.result.UpdateResult.acknowledged(0L, 0L, null));
        when(mongo.upsert(any(org.springframework.data.mongodb.core.query.Query.class),
                any(org.springframework.data.mongodb.core.query.Update.class), eq(ResourceStudyState.class)))
                .thenReturn(com.mongodb.client.result.UpdateResult.acknowledged(1L, 1L, null));
        when(mongo.insert(any(ResourceStudyEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(ResourceStudyEvent.class)))
                .thenReturn(List.of());

        var evidence = service.confirmComplete("roadmap", "node", ResourceStudyService.NODE_CONTENT,
                "allocation-one", "ee9c2ed9-7403-4cd5-9c52-751705b61486", "student");

        assertThat(evidence.completedAt()).isEqualTo(clock.instant());
        assertThat(evidence.contentRevision()).isEqualTo(persisted.getContentRevision());
        assertThat(evidence.completionEvidenceType()).isEqualTo("SELF_CONFIRMED");
        verify(allocations).requireLearnerAllocationForRoadmap("allocation-one", "roadmap", "student");

        var stateQuery = org.mockito.ArgumentCaptor.forClass(org.springframework.data.mongodb.core.query.Query.class);
        var stateUpdate = org.mockito.ArgumentCaptor.forClass(org.springframework.data.mongodb.core.query.Update.class);
        verify(mongo).upsert(stateQuery.capture(), stateUpdate.capture(), eq(ResourceStudyState.class));
        var identity = stateQuery.getValue().getQueryObject().get("_id");
        @SuppressWarnings("unchecked")
        var insertedFields = (java.util.Map<String, Object>) stateUpdate.getValue().getUpdateObject().get("$setOnInsert");
        assertThat(insertedFields).containsEntry("userId", "student")
                .containsEntry("allocationId", "allocation-one")
                .containsEntry("roadmapId", "roadmap")
                .containsEntry("nodeId", "node")
                .containsEntry("resourceId", ResourceStudyService.NODE_CONTENT)
                .containsEntry("contentRevision", persisted.getContentRevision())
                .containsEntry("completionEvidenceType", "SELF_CONFIRMED");

        var event = org.mockito.ArgumentCaptor.forClass(ResourceStudyEvent.class);
        verify(mongo).insert(event.capture());
        assertThat(event.getValue().getStateId()).isEqualTo(identity);
        assertThat(event.getValue().getUserId()).isEqualTo("student");
        assertThat(event.getValue().getKind()).isEqualTo("CONTENT_SELF_CONFIRMED");
    }

    @Test
    void confirmingPersonalLearningContentPersistsThePersonalScope() {
        var persisted = new ResourceStudyState();
        persisted.setUserId("student");
        persisted.setRoadmapId("roadmap");
        persisted.setNodeId("node");
        persisted.setResourceId(ResourceStudyService.NODE_CONTENT);
        persisted.setContentRevision(ResourceStudyService.contentRevisionFor(
                ResourceStudyService.NODE_CONTENT, "CONTENT", "<p>Lesson</p>"));
        persisted.setCompletedAt(clock.instant());
        persisted.setCompletionEvidenceType("SELF_CONFIRMED");

        java.util.concurrent.atomic.AtomicInteger stateReads = new java.util.concurrent.atomic.AtomicInteger();
        when(mongo.findById(anyString(), eq(ResourceStudyState.class))).thenAnswer(invocation ->
                stateReads.incrementAndGet() == 1 ? null : persisted);
        when(mongo.updateFirst(any(org.springframework.data.mongodb.core.query.Query.class),
                any(org.springframework.data.mongodb.core.query.Update.class), eq(ResourceStudyState.class)))
                .thenReturn(com.mongodb.client.result.UpdateResult.acknowledged(0L, 0L, null));
        when(mongo.upsert(any(org.springframework.data.mongodb.core.query.Query.class),
                any(org.springframework.data.mongodb.core.query.Update.class), eq(ResourceStudyState.class)))
                .thenReturn(com.mongodb.client.result.UpdateResult.acknowledged(1L, 1L, null));
        when(mongo.insert(any(ResourceStudyEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(ResourceStudyEvent.class)))
                .thenReturn(List.of());

        var evidence = service.confirmComplete("roadmap", "node", ResourceStudyService.NODE_CONTENT,
                null, "08f8ce4b-e651-42d2-97ad-1f72bab2b6b6", "student");

        assertThat(evidence.completedAt()).isEqualTo(clock.instant());
        assertThat(evidence.contentRevision()).isEqualTo(persisted.getContentRevision());
        verify(allocations, never()).requireLearnerAllocationForRoadmap(anyString(), anyString(), anyString());

        var stateQuery = org.mockito.ArgumentCaptor.forClass(org.springframework.data.mongodb.core.query.Query.class);
        var stateUpdate = org.mockito.ArgumentCaptor.forClass(org.springframework.data.mongodb.core.query.Update.class);
        verify(mongo).upsert(stateQuery.capture(), stateUpdate.capture(), eq(ResourceStudyState.class));
        var identity = stateQuery.getValue().getQueryObject().get("_id");
        @SuppressWarnings("unchecked")
        var insertedFields = (java.util.Map<String, Object>) stateUpdate.getValue().getUpdateObject().get("$setOnInsert");
        assertThat(insertedFields).containsEntry("userId", "student")
                .containsEntry("roadmapId", "roadmap")
                .containsEntry("nodeId", "node")
                .containsEntry("resourceId", ResourceStudyService.NODE_CONTENT)
                .containsEntry("contentRevision", persisted.getContentRevision())
                .containsEntry("completionEvidenceType", "SELF_CONFIRMED")
                .containsKey("allocationId");
        assertThat(insertedFields.get("allocationId")).isNull();

        var event = org.mockito.ArgumentCaptor.forClass(ResourceStudyEvent.class);
        verify(mongo).insert(event.capture());
        assertThat(event.getValue().getStateId()).isEqualTo(identity);
        assertThat(event.getValue().getUserId()).isEqualTo("student");
        assertThat(event.getValue().getKind()).isEqualTo("CONTENT_SELF_CONFIRMED");
    }

    @Test
    void nodeContentOpenWithoutValidFirstReadEvidenceDoesNotCreateSessionOrState() {
        assertThatThrownBy(() -> service.open("roadmap", "node", ResourceStudyService.NODE_CONTENT, null,
                "ee9c2ed9-7403-4cd5-9c52-751705b61486", "student"))
                .isInstanceOf(AppException.class);

        verify(mongo, never()).findAndModify(any(), any(), any(), eq(ResourceStudyState.class));
        verify(mongo, never()).insert(any(ResourceStudySession.class));
        verify(mongo, never()).insert(any(ResourceStudyEvent.class));
    }

    @Test
    void videoCompletionUsesSequentialEightyPercentFrontier() {
        ResourceStudyEvent first = new ResourceStudyEvent();
        first.setVideoStartMillis(0L); first.setVideoEndMillis(3000L);
        ResourceStudyEvent replay = new ResourceStudyEvent();
        replay.setVideoStartMillis(1000L); replay.setVideoEndMillis(3000L);
        ResourceStudyEvent later = new ResourceStudyEvent();
        later.setVideoStartMillis(3000L); later.setVideoEndMillis(6000L);
        assertThat(ResourceStudyService.coverage(List.of(first, replay, later))).isEqualTo(6000L);
        assertThat(ResourceStudyService.meetsVideoThreshold(7199, 9000)).isFalse();
        assertThat(ResourceStudyService.meetsVideoThreshold(7200, 9000)).isTrue();
        assertThat(ResourceStudyService.meetsVideoThreshold(7201, 9000)).isTrue();
        assertThat(ResourceStudyService.meetsVideoThreshold(Long.MAX_VALUE, Long.MAX_VALUE)).isTrue();
    }

    @Test
    void overlappingTabsDoNotDoubleCountActiveStudyTime() {
        ResourceStudyEvent first = new ResourceStudyEvent();
        first.setActiveStartAt(Instant.parse("2026-11-07T00:00:00Z"));
        first.setActiveEndAt(Instant.parse("2026-11-07T00:00:05Z"));
        ResourceStudyEvent secondTab = new ResourceStudyEvent();
        secondTab.setActiveStartAt(Instant.parse("2026-11-07T00:00:03Z"));
        secondTab.setActiveEndAt(Instant.parse("2026-11-07T00:00:08Z"));
        assertThat(ResourceStudyService.activeTimeMillis(List.of(first, secondTab))).isEqualTo(8000);
    }

    @Test
    void sameResourceRevisionSurvivesOtherPublishButFileChangeGetsNewRevision() {
        String first = service.get("roadmap", "node", "pdf", null, "student").contentRevision();
        when(mongo.findById("roadmap", RoadmapPublishedCurrent.class)).thenReturn(RoadmapPublishedCurrent.builder()
                .roadmapId("roadmap").publishEventId("second-publish")
                .nodes(List.of(Node.builder().nodeId("node").content("<p>Different node text</p>")
                        .resources(List.of(ResourceNode.builder().resourceId("pdf").fileId("file-one")
                                .kind("PDF").build())).build())).build());
        assertThat(service.get("roadmap", "node", "pdf", null, "student").contentRevision()).isEqualTo(first);
        when(mongo.findById("roadmap", RoadmapPublishedCurrent.class)).thenReturn(RoadmapPublishedCurrent.builder()
                .roadmapId("roadmap").nodes(List.of(Node.builder().nodeId("node")
                        .resources(List.of(ResourceNode.builder().resourceId("pdf").fileId("file-two")
                                .kind("PDF").build())).build())).build());
        assertThat(service.get("roadmap", "node", "pdf", null, "student").contentRevision()).isNotEqualTo(first);
    }

    @Test
    void legacyPublishedVersionCanResolveResourceWithoutCurrentDocument() {
        when(mongo.findById("roadmap", RoadmapPublishedCurrent.class)).thenReturn(null);
        when(mongo.findOne(any(org.springframework.data.mongodb.core.query.Query.class),
                eq(RoadmapPublishedVersion.class))).thenReturn(RoadmapPublishedVersion.builder()
                .roadmapId("roadmap").nodes(List.of(Node.builder().nodeId("node")
                        .resources(List.of(ResourceNode.builder().resourceId("legacy-pdf")
                                .fileId("old-file").kind("PDF").title("Old PDF").build())).build())).build());
        assertThat(service.get("roadmap", "node", "legacy-pdf", null, "student").contentRevision()).isNotBlank();
    }

    @Test
    void sameLearnerCreatesIndependentSessionsAndClassScopes() {
        List<ResourceStudySession> sessions = new ArrayList<>();
        when(mongo.insert(any(ResourceStudySession.class))).thenAnswer(invocation -> {
            ResourceStudySession session = invocation.getArgument(0); sessions.add(session); return session;
        });
        service.open("roadmap", "node", "pdf", "allocation-one", "4dc902a3-a1f2-43c5-aa44-9dd486bf01c8", "student");
        service.open("roadmap", "node", "pdf", "allocation-one", "ded15baf-b5c0-4f5b-a45b-48344c6986ef", "student");
        service.open("roadmap", "node", "pdf", "allocation-two", "8f51019a-d623-4467-a2fa-0186d2e88033", "student");
        assertThat(sessions).hasSize(3);
        assertThat(sessions.get(0).getStateId()).isEqualTo(sessions.get(1).getStateId());
        assertThat(sessions.get(2).getStateId()).isNotEqualTo(sessions.get(0).getStateId());
        verify(allocations, times(2)).requireLearnerAllocationForRoadmap("allocation-one", "roadmap", "student");
        verify(allocations).requireLearnerAllocationForRoadmap("allocation-two", "roadmap", "student");
    }

    @Test
    void revokedAllocationDeniesEvidenceBeforeReadingPublished() {
        doThrow(new AppException(com.techmap.shared.exception.ErrorCode.FORBIDDEN)).when(allocations)
                .requireLearnerAllocationForRoadmap("revoked", "roadmap", "student");
        assertThatThrownBy(() -> service.get("roadmap", "node", "pdf", "revoked", "student"))
                .isInstanceOf(AppException.class);
        verify(mongo, never()).findById("roadmap", RoadmapPublishedCurrent.class);
    }

    @Test
    void pdfNeedsReachedEndButDocxCanBeSelfConfirmed() {
        when(mongo.insert(any(ResourceStudySession.class))).thenAnswer(invocation -> invocation.getArgument(0));
        String sessionId = service.open("roadmap", "node", "pdf", null,
                "ee9c2ed9-7403-4cd5-9c52-751705b61486", "student").sessionId();
        org.mockito.ArgumentCaptor<ResourceStudySession> captured = org.mockito.ArgumentCaptor.forClass(ResourceStudySession.class);
        verify(mongo).insert(captured.capture());
        when(mongo.findById(sessionId, ResourceStudySession.class)).thenReturn(captured.getValue());
        assertThatThrownBy(() -> service.complete("roadmap", "node", "pdf", null, sessionId,
                "ba38695a-0088-4293-8d19-6e31baaf1cce", "student"))
                .isInstanceOfSatisfying(AppException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(
                                com.techmap.shared.exception.ErrorCode.RESOURCE_READER_END_REQUIRED));
    }
}
