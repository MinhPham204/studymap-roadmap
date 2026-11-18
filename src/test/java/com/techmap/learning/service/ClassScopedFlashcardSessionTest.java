package com.techmap.learning.service;

import com.techmap.classes.*;
import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.entity.*;
import com.techmap.learning.repository.*;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClassScopedFlashcardSessionTest {
    final FlashcardSetRepository sets = mock(FlashcardSetRepository.class);
    final FlashcardStudySessionRepository sessions = mock(FlashcardStudySessionRepository.class);
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    final FlashcardService service = new FlashcardService(sets, sessions, mock(RoadMapRepository.class),
            mock(RoadmapAssetMutationGuard.class), mock(AssetDuplicateRequestService.class), mongo,
            mock(RoadmapVersionService.class), allocations, mock(ClassActivityPlacementService.class));
    final Map<String, FlashcardStudySession> saved = new LinkedHashMap<>();
    final FlashcardSet set = FlashcardSet.builder().title("Original").teacherId("teacher").visible(true)
            .cards(List.of(FlashcardSet.Card.builder().id("card").frontContent("Question").backContent("Original answer").orderIndex(0).build())).build();

    ClassScopedFlashcardSessionTest() {
        set.setId("set");
        when(sets.findByIdAndDeletedFalse("set")).thenReturn(Optional.of(set));
        for (String allocationId : List.of("allocation-a", "allocation-b")) {
            var allocation = ClassRoadmapAllocation.builder().id(allocationId).classId("class-" + allocationId).roadmapId("roadmap").build();
            when(allocations.requireLearnerAllocation(allocationId, "student")).thenReturn(allocation);
            for (String logicalId : List.of("position-1", "position-2")) {
                when(allocations.requireLearnerActivity(allocationId, logicalId, com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.FLASHCARD, "set", "student"))
                        .thenReturn(new ClassRoadmapAllocationService.ActivityAccess(allocation, logicalId, null, "node"));
                when(allocations.effectiveSchedule(allocation, "node", logicalId))
                        .thenReturn(new ClassRoadmapAllocationDtos.EffectiveSchedule(null, Instant.parse("2020-01-01T00:00:00Z")));
            }
        }
        when(sessions.save(any())).thenAnswer(call -> {
            var value = call.getArgument(0, FlashcardStudySession.class);
            if (value.getId() == null) value.setId(UUID.randomUUID().toString());
            saved.put(value.getId(), value); return value;
        });
        when(sessions.findByIdAndStudentId(anyString(), anyString())).thenAnswer(call -> {
            var value = saved.get(call.getArgument(0, String.class));
            return value != null && value.getStudentId().equals(call.getArgument(1)) ? Optional.of(value) : Optional.empty();
        });
        when(mongo.findOne(any(Query.class), eq(FlashcardStudySession.class))).thenAnswer(call -> {
            var query = call.getArgument(0, Query.class).getQueryObject();
            return saved.values().stream().filter(value -> value.getStatus() == FlashcardStudySession.Status.IN_PROGRESS
                    && Objects.equals(value.getAllocationId(), query.get("allocationId"))
                    && Objects.equals(value.getLogicalActivityId(), query.get("logicalActivityId"))).findFirst().orElse(null);
        });
    }

    @Test void twoPositionsAndTwoClassesHaveIndependentSessionsAndImmutableCards() {
        var first = service.startSession("set", "student", "allocation-a", "position-1");
        var second = service.startSession("set", "student", "allocation-a", "position-2");
        var otherClass = service.startSession("set", "student", "allocation-b", "position-1");
        assertThat(Set.of(first.getId(), second.getId(), otherClass.getId())).hasSize(3);
        assertThat(service.startSession("set", "student", "allocation-a", "position-1").getId()).isEqualTo(first.getId());
        set.setTitle("Changed"); set.getCards().getFirst().setBackContent("Changed answer");
        var resumed = service.getSession(first.getId(), "student");
        assertThat(resumed.getFlashcardSet().getTitle()).isEqualTo("Original");
        assertThat(resumed.getFlashcardSet().getCards().getFirst().getBackContent()).isEqualTo("Original answer");
        service.rateCard(first.getId(), "card", FlashcardDtos.RateCardRequest.builder().rating(FlashcardStudySession.Rating.REMEMBERED).currentIndex(0).build(), "student");
        assertThat(service.getSession(second.getId(), "student").getProgress()).isEmpty();
        assertThat(service.completeSession(first.getId(), "student").getLate()).isTrue();
        assertThat(service.getSession(otherClass.getId(), "student").getStatus()).isEqualTo(FlashcardStudySession.Status.IN_PROGRESS);
    }

    @Test void reopensLegacyFrozenSessionsWithoutReadingMutableCards() {
        var legacy = FlashcardStudySession.builder().setId("set").studentId("student")
                .allocationId("allocation-a").classId("class-allocation-a").roadmapId("roadmap")
                .setSnapshot(set).build();
        legacy.setId("legacy");
        saved.put("legacy", legacy);
        assertThat(service.getSession("legacy", "student").getFlashcardSet().getTitle()).isEqualTo("Original");
        legacy.setRoadmapId("another-roadmap");
        assertThatThrownBy(() -> service.getSession("legacy", "student")).isInstanceOf(RuntimeException.class);
    }

    @Test void completionNeedsAllSnapshotCardsAndRevocationBlocksEveryMutationAndRead() {
        var session = service.startSession("set", "student", "allocation-a", "position-1");
        assertThatThrownBy(() -> service.completeSession(session.getId(), "student")).isInstanceOf(RuntimeException.class);
        when(allocations.requireLearnerAllocation("allocation-a", "student")).thenThrow(new com.techmap.shared.exception.AppException(com.techmap.shared.exception.ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.getSession(session.getId(), "student")).isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThatThrownBy(() -> service.rateCard(session.getId(), "card", FlashcardDtos.RateCardRequest.builder().rating(FlashcardStudySession.Rating.HARD).currentIndex(0).build(), "student"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThatThrownBy(() -> service.completeSession(session.getId(), "student")).isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThat(saved.get(session.getId()).getProgress()).isEmpty();
        assertThatThrownBy(() -> service.getSession(session.getId(), "outsider")).isInstanceOf(RuntimeException.class);
    }
}
