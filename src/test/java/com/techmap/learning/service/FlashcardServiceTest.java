package com.techmap.learning.service;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.entity.FlashcardStudySession;
import com.techmap.learning.repository.FlashcardSetRepository;
import com.techmap.learning.repository.FlashcardStudySessionRepository;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import com.techmap.learning.service.AssetDuplicateRequestService;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.data.mongodb.core.MongoTemplate;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassActivityPlacementService;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FlashcardServiceTest {

  @Mock FlashcardSetRepository setRepository;
  @Mock FlashcardStudySessionRepository sessionRepository;
  @Mock RoadMapRepository roadMapRepository;
  @Mock RoadmapAssetMutationGuard assetMutationGuard;
  @Mock AssetDuplicateRequestService duplicateRequests;
  @Mock MongoTemplate mongo;
  @Mock RoadmapVersionService roadmapVersions;
  @Mock ClassRoadmapAllocationService allocations;
  @Mock ClassActivityPlacementService placements;

  FlashcardService service;

  @BeforeEach
  void setUp() {
    org.mockito.Mockito.lenient().when(assetMutationGuard.isMutable(any(), org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(true);
    org.mockito.Mockito.lenient().when(duplicateRequests.reserve(any(), any(), any(), any(), any()))
        .thenReturn(new AssetDuplicateRequestService.Reservation("reservation", null));
    service = new FlashcardService(setRepository, sessionRepository, roadMapRepository, assetMutationGuard, duplicateRequests,
        mongo, roadmapVersions, allocations, placements);
  }

  private FlashcardSet ownedFreeSet() {
    FlashcardSet set = FlashcardSet.builder()
        .teacherId("teacher-1")
        .visible(false)
        .cards(new ArrayList<>(List.of(card("c1", "HTTP", "Protocol", 0))))
        .build();
    set.setId("set-1");
    set.setDeleted(false);
    when(setRepository.findByIdAndDeletedFalse("set-1")).thenReturn(Optional.of(set));
    return set;
  }

  /** Every write path of a set that is attached to Published or a class placement must be refused. */
  @Test
  void immutableSetRejectsEveryWritePathAndWritesNothing() {
    ownedFreeSet();
    when(assetMutationGuard.isMutable(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.FLASHCARD, "set-1"))
        .thenReturn(false);
    var card = FlashcardDtos.CardRequest.builder().frontContent("A").backContent("B").build();
    var file = new MockMultipartFile("file", "cards.csv", "text/csv", "Front,Back\nDNS,Domain Name System\n".getBytes());
    java.util.Map<String, org.junit.jupiter.api.function.Executable> writes = new java.util.LinkedHashMap<>();
    writes.put("updateSet", () -> service.updateSet("set-1", FlashcardDtos.UpdateSetRequest.builder().build(), "teacher-1"));
    writes.put("toggleVisibility", () -> service.toggleVisibility("set-1", true, "teacher-1"));
    writes.put("deleteSet", () -> service.deleteSet("set-1", "teacher-1"));
    writes.put("addCard", () -> service.addCard("set-1", card, "teacher-1"));
    writes.put("updateCard", () -> service.updateCard("set-1", "c1", card, "teacher-1"));
    writes.put("deleteCard", () -> service.deleteCard("set-1", "c1", "teacher-1"));
    writes.put("reorderCards", () -> service.reorderCards("set-1",
        FlashcardDtos.ReorderRequest.builder().cardIds(List.of("c1")).build(), "teacher-1"));
    writes.put("importCards", () -> service.importCards("set-1", file, false, "teacher-1"));
    writes.put("importCards(replace)", () -> service.importCards("set-1", file, true, "teacher-1"));

    writes.forEach((name, write) -> assertThatThrownBy(write::execute)
        .as(name)
        .isInstanceOfSatisfying(com.techmap.learning.exception.AppException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(com.techmap.learning.exception.ErrorCode.LEARNING_ASSET_IMMUTABLE)));

    verify(setRepository, never()).save(any(FlashcardSet.class));
  }

  @Test
  void freeSetStillAcceptsCardEdits() {
    FlashcardSet set = ownedFreeSet();
    when(setRepository.save(any(FlashcardSet.class))).thenAnswer(invocation -> invocation.getArgument(0));

    service.addCard("set-1", FlashcardDtos.CardRequest.builder().frontContent("DNS").backContent("Names").build(), "teacher-1");

    assertThat(set.getCards()).hasSize(2);
    verify(setRepository).save(any(FlashcardSet.class));
  }

  @Test
  void importCards_skipsInvalidAndDuplicateRows() {
    FlashcardSet set = FlashcardSet.builder()
        .teacherId("teacher-1")
        .visible(false)
        .cards(new ArrayList<>(List.of(card("existing", "HTTP", "Protocol", 0))))
        .build();
    set.setId("set-1");
    set.setDeleted(false);
    when(setRepository.findByIdAndDeletedFalse("set-1")).thenReturn(Optional.of(set));
    when(setRepository.save(any(FlashcardSet.class))).thenAnswer(invocation -> invocation.getArgument(0));
    MockMultipartFile file = new MockMultipartFile(
        "file",
        "cards.csv",
        "text/csv",
        ("Front,Back,Hint\n"
            + "HTTP,Protocol,duplicate\n"
            + "DNS,Domain Name System,network\n"
            + "Missing,,invalid\n").getBytes());

    FlashcardDtos.ImportResponse response = service.importCards("set-1", file, false, "teacher-1");

    assertThat(response.getImportedCount()).isEqualTo(1);
    assertThat(response.getSkippedCount()).isEqualTo(2);
    assertThat(response.getFlashcardSet().getCards()).hasSize(2);
    assertThat(response.getErrors()).anyMatch(message -> message.contains("duplicate"));
    assertThat(response.getErrors()).anyMatch(message -> message.contains("Row 4"));
  }

  @Test
  void createLibrarySetListsAnUnattachedAssetWithoutLearnerVisibility() {
    when(setRepository.save(any(FlashcardSet.class))).thenAnswer(invocation -> {
      FlashcardSet saved = invocation.getArgument(0); saved.setId("library-set"); return saved;
    });

    var response = service.createLibrarySet("Library cards", "Description", "teacher-1");

    org.mockito.ArgumentCaptor<FlashcardSet> captor = org.mockito.ArgumentCaptor.forClass(FlashcardSet.class);
    verify(setRepository).save(captor.capture());
    assertThat(response.getId()).isEqualTo("library-set");
    assertThat(captor.getValue().getLibraryListed()).isTrue();
    assertThat(captor.getValue().getRoadmapId()).isNull();
    assertThat(captor.getValue().getNodeId()).isNull();
    assertThat(captor.getValue().getVisible()).isFalse();
  }

  @Test
  void createsRoadmapSetAndItsFirstValidCardsInOneSave() {
    var roadmap = com.techmap.roadmap.entity.RoadMap.builder().ownerId("teacher-1").permissions(List.of()).build();
    when(roadMapRepository.findByIdAndIsDeletedFalse("roadmap-1")).thenReturn(Optional.of(roadmap));
    when(setRepository.save(any(FlashcardSet.class))).thenAnswer(invocation -> {
      FlashcardSet saved = invocation.getArgument(0); saved.setId("roadmap-set"); return saved;
    });
    var request = FlashcardDtos.CreateSetRequest.builder().title("Vocabulary").roadmapId("roadmap-1").visible(false).build();
    var cards = List.of(FlashcardDtos.CardRequest.builder().frontContent("  term ").backContent(" meaning ").build());

    var result = service.createSetWithInitialCards(request, cards, "teacher-1");

    org.mockito.ArgumentCaptor<FlashcardSet> saved = org.mockito.ArgumentCaptor.forClass(FlashcardSet.class);
    verify(setRepository).save(saved.capture());
    assertThat(result.getId()).isEqualTo("roadmap-set");
    assertThat(saved.getValue().getRoadmapId()).isEqualTo("roadmap-1");
    assertThat(saved.getValue().getNodeId()).isNull();
    assertThat(saved.getValue().getCards()).singleElement().satisfies(card -> {
      assertThat(card.getFrontContent()).isEqualTo("term");
      assertThat(card.getBackContent()).isEqualTo("meaning");
    });
  }

  @Test
  void rejectsEmptyOrIncompleteInitialFlashcardsWithoutSavingASet() {
    var request = FlashcardDtos.CreateSetRequest.builder().title("Vocabulary").roadmapId("roadmap-1").build();
    assertThatThrownBy(() -> service.createSetWithInitialCards(request, List.of(), "teacher-1"))
        .isInstanceOf(com.techmap.learning.exception.AppException.class);
    assertThatThrownBy(() -> service.createSetWithInitialCards(request,
        List.of(FlashcardDtos.CardRequest.builder().frontContent("term").backContent(" ").build()), "teacher-1"))
        .isInstanceOf(com.techmap.learning.exception.AppException.class);
    verify(setRepository, never()).save(any(FlashcardSet.class));
    org.mockito.Mockito.verifyNoInteractions(roadMapRepository);
  }

  @Test
  void duplicateSetCopiesCardsWithNewIdsAndDropsRoadmapSchedule() {
    FlashcardSet source = FlashcardSet.builder().teacherId("teacher-1").title("Source")
        .roadmapId("roadmap-1").nodeId("node-1").visible(true)
        .startDate(LocalDateTime.now()).endDate(LocalDateTime.now().plusDays(1))
        .cards(new ArrayList<>(List.of(card("old-card", "Front", "Back", 0)))).build();
    source.setId("set-source");
    source.setDeleted(false);
    when(setRepository.findByIdAndDeletedFalse("set-source")).thenReturn(Optional.of(source));
    when(setRepository.save(any(FlashcardSet.class))).thenAnswer(invocation -> invocation.getArgument(0));

    var result = service.duplicateSet("set-source", new FlashcardDtos.DuplicateSetRequest("Copied", "duplicate-request"), "teacher-1");

    org.mockito.ArgumentCaptor<FlashcardSet> captor = org.mockito.ArgumentCaptor.forClass(FlashcardSet.class);
    verify(setRepository).save(captor.capture());
    FlashcardSet copy = captor.getValue();
    assertThat(result.getTitle()).isEqualTo("Copied");
    assertThat(copy.getId()).isNull();
    assertThat(copy.getRoadmapId()).isNull();
    assertThat(copy.getNodeId()).isNull();
    assertThat(copy.getStartDate()).isNull();
    assertThat(copy.getEndDate()).isNull();
    assertThat(copy.getVisible()).isFalse();
    assertThat(copy.getCards()).singleElement().satisfies(copiedCard ->
        assertThat(copiedCard.getId()).isNotEqualTo("old-card"));
  }

  @Test
  void startSession_returnsExistingInProgressSession() {
    FlashcardSet set = FlashcardSet.builder()
        .teacherId("teacher-1")
        .roadmapId("roadmap-1")
        .visible(true)
        .cards(List.of(card("card-1", "Front", "Back", 0)))
        .build();
    set.setId("set-1");
    set.setDeleted(false);
    FlashcardStudySession existing = FlashcardStudySession.builder()
        .setId("set-1")
        .studentId("student-1")
        .startedAt(LocalDateTime.now())
        .build();
    existing.setId("session-1");
    when(setRepository.findByIdAndDeletedFalse("set-1")).thenReturn(Optional.of(set));
    when(sessionRepository.findFirstBySetIdAndStudentIdAndAllocationIdIsNullAndStatusOrderByCreatedAtDesc(
        "set-1", "student-1", FlashcardStudySession.Status.IN_PROGRESS)).thenReturn(Optional.of(existing));
    var roadmap = com.techmap.roadmap.entity.RoadMap.builder()
        .permissions(List.of(com.techmap.roadmap.entity.RoadMapAccessPermission.builder()
            .userId("student-1").build()))
        .build();
    when(roadMapRepository.findByIdAndIsDeletedFalse("roadmap-1")).thenReturn(Optional.of(roadmap));

    FlashcardDtos.SessionResponse response = service.startSession("set-1", "student-1");

    assertThat(response.getId()).isEqualTo("session-1");
    verify(sessionRepository, never()).save(any());
  }

  @Test
  void publishedSetDetailAllowsRoadmapViewerButOnlyForCurrentPublishedAttachment() {
    FlashcardSet set = FlashcardSet.builder().teacherId("asset-owner").title("Shared Published set")
        .cards(List.of(card("card-1", "Front", "Back", 0))).build();
    set.setId("set-1"); set.setDeleted(false);
    when(roadmapVersions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder()
        .attachments(List.of(RoadmapActivityAttachment.builder().assetType(RoadmapActivityAttachment.AssetType.FLASHCARD)
            .assetId("set-1").scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node-1").build())).build());
    when(setRepository.findByIdAndDeletedFalse("set-1")).thenReturn(Optional.of(set));

    var result = service.getPublishedSetForRoadmap("set-1", "roadmap-1");

    assertThat(result.getTitle()).isEqualTo("Shared Published set");
    assertThat(result.getCards()).hasSize(1);
  }

  @Test
  void publishedFlashcardListUsesOnlyCurrentManifestAndKeepsManifestOrder() {
    FlashcardSet first = FlashcardSet.builder().title("First").cards(List.of(card("c1", "F", "B", 0))).build();
    first.setId("set-1"); first.setDeleted(false);
    FlashcardSet second = FlashcardSet.builder().title("Second").cards(List.of(card("c2", "F", "B", 0))).build();
    second.setId("set-2"); second.setDeleted(false);
    when(roadmapVersions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().attachments(List.of(
        RoadmapActivityAttachment.builder().assetType(RoadmapActivityAttachment.AssetType.FLASHCARD).assetId("set-2").build(),
        RoadmapActivityAttachment.builder().assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-1").build(),
        RoadmapActivityAttachment.builder().assetType(RoadmapActivityAttachment.AssetType.FLASHCARD).assetId("set-1").build(),
        RoadmapActivityAttachment.builder().assetType(RoadmapActivityAttachment.AssetType.FLASHCARD).assetId("set-2").build()
    )).build());
    when(setRepository.findByIdAndDeletedFalse("set-2")).thenReturn(Optional.of(second));
    when(setRepository.findByIdAndDeletedFalse("set-1")).thenReturn(Optional.of(first));
    when(sessionRepository.findBySetIdAndStudentId("set-2", "student-1")).thenReturn(List.of());
    when(sessionRepository.findBySetIdAndStudentId("set-1", "student-1")).thenReturn(List.of());

    var result = service.getPublishedSetsForRoadmap("roadmap-1", "student-1");

    assertThat(result).extracting(FlashcardDtos.SetResponse::getId).containsExactly("set-2", "set-1");
    assertThat(result).allSatisfy(set -> assertThat(set.getProgress()).isNotNull());
  }

  @Test
  void publishedSessionUsesCurrentManifestBeforeCreatingSession() {
    FlashcardSet set = FlashcardSet.builder().teacherId("asset-owner").title("Published cards")
        .cards(List.of(card("card-1", "Front", "Back", 0))).build();
    set.setId("set-1"); set.setDeleted(false);
    when(roadmapVersions.getCurrent("public-roadmap")).thenReturn(RoadmapPublishedResponse.builder().attachments(List.of(
        RoadmapActivityAttachment.builder().assetType(RoadmapActivityAttachment.AssetType.FLASHCARD).assetId("set-1").build()
    )).build());
    when(setRepository.findByIdAndDeletedFalse("set-1")).thenReturn(Optional.of(set));
    when(sessionRepository.findFirstBySetIdAndStudentIdAndAllocationIdIsNullAndStatusOrderByCreatedAtDesc(
        "set-1", "student-1", FlashcardStudySession.Status.IN_PROGRESS)).thenReturn(Optional.empty());
    when(sessionRepository.save(any(FlashcardStudySession.class))).thenAnswer(invocation -> {
      var saved = invocation.getArgument(0, FlashcardStudySession.class); saved.setId("session-1"); return saved;
    });

    var result = service.startPublishedSession("set-1", "public-roadmap", "student-1");

    assertThat(result.getId()).isEqualTo("session-1");
    verify(sessionRepository).save(any(FlashcardStudySession.class));
  }

  @Test
  void publishedSessionRejectsFlashcardThatIsNotInCurrentManifest() {
    when(roadmapVersions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().attachments(List.of()).build());

    assertThatThrownBy(() -> service.startPublishedSession("unattached-set", "roadmap-1", "student-1"))
        .isInstanceOf(com.techmap.learning.exception.AppException.class);
    verify(sessionRepository, never()).save(any());
  }

  @Test
  void classPlacementMakesHiddenFlashcardAvailableOnlyToThatAllocationMember() {
    FlashcardSet set = FlashcardSet.builder().teacherId("teacher-1").roadmapId("roadmap-1").visible(false)
        .cards(List.of(card("card-1", "Front", "Back", 0))).build();
    set.setId("set-class"); set.setDeleted(false);
    var classroom = new com.techmap.classes.Classroom(); classroom.setId("class-1");
    when(mongo.findById("class-1", com.techmap.classes.Classroom.class)).thenReturn(classroom);
    classroom.setStudents(List.of(new com.techmap.classes.Classroom.Student("student-1", "Student", null)));
    var allocation = com.techmap.classes.ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build();
    var placement = com.techmap.classes.ClassActivityPlacement.builder().logicalActivityId("activity-1").allocationId("allocation-1").roadmapId("roadmap-1")
        .assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.FLASHCARD).assetId("set-class").active(true).build();
    when(roadmapVersions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().name("Roadmap").attachments(List.of()).build());
    when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), org.mockito.ArgumentMatchers.eq(com.techmap.classes.Classroom.class)))
        .thenReturn(List.of(classroom), List.of(classroom));
    when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), org.mockito.ArgumentMatchers.eq(com.techmap.classes.ClassRoadmapAllocation.class)))
        .thenReturn(List.of(allocation), List.of(allocation));
    when(placements.listForLearner("class-1", "allocation-1", "student-1")).thenReturn(List.of(placement));
    when(setRepository.findByIdAndDeletedFalse("set-class")).thenReturn(Optional.of(set));
    when(roadMapRepository.findByIdAndIsDeletedFalse("roadmap-1")).thenReturn(Optional.of(com.techmap.roadmap.entity.RoadMap.builder().name("Roadmap").permissions(List.of()).build()));
    when(allocations.requireLearnerActivity("allocation-1", "activity-1", RoadmapActivityAttachment.AssetType.FLASHCARD, "set-class", "student-1"))
        .thenReturn(new ClassRoadmapAllocationService.ActivityAccess(allocation, "activity-1", "placement-1", null));
    when(allocations.effectiveSchedule(allocation, null, "activity-1"))
        .thenReturn(new com.techmap.classes.ClassRoadmapAllocationDtos.EffectiveSchedule(null, null));
    when(sessionRepository.save(any(FlashcardStudySession.class))).thenAnswer(invocation -> {
      var saved = invocation.getArgument(0, FlashcardStudySession.class); saved.setId("session-1"); return saved;
    });

    var available = service.getAvailableSets("student-1");
    var session = service.startSession("set-class", "student-1", "allocation-1", "activity-1");

    assertThat(available).extracting(FlashcardDtos.SetResponse::getId).containsExactly("set-class");
    assertThat(session.getId()).isEqualTo("session-1");
    org.mockito.Mockito.verify(placements, org.mockito.Mockito.atLeastOnce()).listForLearner("class-1", "allocation-1", "student-1");
  }

  private FlashcardSet.Card card(String id, String front, String back, int order) {
    return FlashcardSet.Card.builder().id(id).frontContent(front).backContent(back).orderIndex(order).build();
  }
}
