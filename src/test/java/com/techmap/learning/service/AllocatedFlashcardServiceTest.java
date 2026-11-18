package com.techmap.learning.service;

import com.techmap.classes.*;
import com.techmap.learning.entity.*;
import com.techmap.learning.repository.*;
import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class AllocatedFlashcardServiceTest {
    final FlashcardSetRepository sets = mock(FlashcardSetRepository.class);
    final FlashcardStudySessionRepository sessions = mock(FlashcardStudySessionRepository.class);
    final RoadMapRepository roadmaps = mock(RoadMapRepository.class);
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    final ClassActivityPlacementService placements = mock(ClassActivityPlacementService.class);
    final FlashcardService service = new FlashcardService(sets, sessions, roadmaps, mock(RoadmapAssetMutationGuard.class),
            mock(AssetDuplicateRequestService.class), mongo, versions, allocations, placements);

    private ClassRoadmapAllocation context(String id, String classId) {
        var allocation = ClassRoadmapAllocation.builder().id(id).classId(classId).roadmapId("roadmap").build();
        var classroom = new Classroom(); classroom.setId(classId); classroom.setName("Class " + classId);
        when(allocations.requireLearnerAllocation(id, "student")).thenReturn(allocation);
        when(allocations.effectiveSchedule(eq(allocation), any(), any()))
                .thenReturn(new ClassRoadmapAllocationDtos.EffectiveSchedule(null, null));
        when(allocations.requireLearnerActivity(id, null, RoadmapActivityAttachment.AssetType.FLASHCARD, "set", "student"))
                .thenReturn(new ClassRoadmapAllocationService.ActivityAccess(allocation, "logical", null, "node"));
        classroom.setStudents(List.of(new Classroom.Student("student", "Student", java.time.Instant.now())));
        when(mongo.findById(classId, Classroom.class)).thenReturn(classroom);
        return allocation;
    }

    private FlashcardSet cards(String title) {
        var set = FlashcardSet.builder().title(title).teacherId("teacher").visible(false)
                .cards(List.of(FlashcardSet.Card.builder().id("card").frontContent("Frozen front").backContent("Back").orderIndex(0).build())).build();
        set.setId("set"); return set;
    }

    private void manifest() {
        when(versions.getCurrent("roadmap")).thenReturn(RoadmapPublishedResponse.builder().name("Published course")
                .attachments(List.of(RoadmapActivityAttachment.builder().assetType(RoadmapActivityAttachment.AssetType.FLASHCARD)
                        .logicalActivityId("logical").assetId("set").build())).build());
    }

    @Test
    void samePublishedSetAppearsInEachClassWithIndependentProgress() {
        var first = context("a1", "c1"); var second = context("a2", "c2");
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of(newClass("c1"), newClass("c2")));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(first, second));
        manifest(); when(sets.findByIdAndDeletedFalse("set")).thenReturn(Optional.of(cards("Shared set")));
        when(mongo.find(any(Query.class), eq(FlashcardStudySession.class))).thenAnswer(call ->
                call.getArgument(0, Query.class).getQueryObject().containsValue("a1") ? List.of(
                FlashcardStudySession.builder().progress(List.of(FlashcardStudySession.CardProgress.builder().cardId("card").build())).build()) : List.of());

        var rows = service.getAvailableSets("student");

        assertThat(rows).extracting(FlashcardDtos.SetResponse::getAllocationId).containsExactly("a1", "a2");
        assertThat(rows).extracting(FlashcardDtos.SetResponse::getClassName).containsExactly("Class c1", "Class c2");
        assertThat(rows).allSatisfy(row -> assertThat(row.getRoadmapName()).isEqualTo("Published course"));
        assertThat(rows.get(0).getProgress().getReviewedCards()).isEqualTo(1);
        assertThat(rows.get(1).getProgress().getReviewedCards()).isZero();
    }

    @Test
    void legacyPublishedCardsRemainVisibleWithoutReadingMutableSourceCards() {
        var allocation = context("a1", "c1");
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of(newClass("c1")));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        when(versions.getCurrent("roadmap")).thenReturn(RoadmapPublishedResponse.builder().name("Legacy course").attachments(List.of()).build());
        when(versions.getLegacyClassFlashcards("roadmap")).thenReturn(List.of(cards("Snapshot set")));

        assertThat(service.getAvailableSets("student")).singleElement().satisfies(row -> {
            assertThat(row.getTitle()).isEqualTo("Snapshot set");
            assertThat(row.getAllocationId()).isEqualTo("a1");
            assertThat(row.getCards()).hasSize(1);
        });
        verifyNoInteractions(sets);
    }

    @Test
    void sessionsAreSeparatedByAllocationFrozenAndRevokedWithMembership() {
        context("a1", "c1"); context("a2", "c2"); manifest();
        var source = cards("Original title");
        when(sets.findByIdAndDeletedFalse("set")).thenReturn(Optional.of(source));
        Map<String, FlashcardStudySession> stored = new HashMap<>();
        when(sessions.save(any(FlashcardStudySession.class))).thenAnswer(invocation -> {
            var session = invocation.getArgument(0, FlashcardStudySession.class);
            session.setId("session-" + session.getAllocationId()); stored.put(session.getId(), session); return session;
        });
        when(sessions.findByIdAndStudentId(anyString(), eq("student")))
                .thenAnswer(invocation -> Optional.ofNullable(stored.get(invocation.getArgument(0))));

        var first = service.startSession("set", "student", "a1");
        var second = service.startSession("set", "student", "a2");
        assertThat(first.getId()).isNotEqualTo(second.getId());
        assertThat(first.getAllocationId()).isEqualTo("a1");
        source.setTitle("Edited draft"); source.getCards().getFirst().setFrontContent("Edited front");
        var reopened = service.getSession(first.getId(), "student");
        assertThat(reopened.getFlashcardSet().getTitle()).isEqualTo("Original title");
        assertThat(reopened.getFlashcardSet().getCards().getFirst().getFrontContent()).isEqualTo("Frozen front");
        when(allocations.requireLearnerAllocation("a1", "student"))
                .thenThrow(new com.techmap.shared.exception.AppException(com.techmap.shared.exception.ErrorCode.FORBIDDEN));
        clearInvocations(sessions);
        assertThatThrownBy(() -> service.getSession(first.getId(), "student"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThatThrownBy(() -> service.completeSession(first.getId(), "student"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThatThrownBy(() -> service.rateCard(first.getId(), "card", FlashcardDtos.RateCardRequest.builder()
                .rating(FlashcardStudySession.Rating.REMEMBERED).currentIndex(0).build(), "student"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verify(sessions, never()).save(any());
    }

    @Test
    void classOverrideReplacesSharedSetAndAnUnassignedSetCannotStart() {
        var allocation = context("a1", "c1"); manifest();
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of(newClass("c1")));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        when(placements.listForLearner("c1", "a1", "student")).thenReturn(List.of(ClassActivityPlacement.builder()
                .logicalActivityId("logical").overridesSharedActivity(true).assetType(RoadmapActivityAttachment.AssetType.FLASHCARD)
                .assetId("replacement").build()));
        var replacement = cards("For this class"); replacement.setId("replacement");
        when(sets.findByIdAndDeletedFalse("replacement")).thenReturn(Optional.of(replacement));
        assertThat(service.getAvailableSets("student")).extracting(FlashcardDtos.SetResponse::getId).containsExactly("replacement");
        when(allocations.requireLearnerActivity("a1", null, RoadmapActivityAttachment.AssetType.FLASHCARD, "set", "student"))
                .thenThrow(new com.techmap.shared.exception.AppException(com.techmap.shared.exception.ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.startSession("set", "student", "a1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verify(sessions, never()).save(any());
    }

    private Classroom newClass(String id) { var classroom = new Classroom(); classroom.setId(id); return classroom; }
}
