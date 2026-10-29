package com.techmap.learning.service;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.entity.FlashcardStudySession;
import com.techmap.learning.repository.FlashcardSetRepository;
import com.techmap.learning.repository.FlashcardStudySessionRepository;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FlashcardServiceTest {

  @Mock FlashcardSetRepository setRepository;
  @Mock FlashcardStudySessionRepository sessionRepository;
  @Mock RoadMapRepository roadMapRepository;

  FlashcardService service;

  @BeforeEach
  void setUp() {
    service = new FlashcardService(setRepository, sessionRepository, roadMapRepository, null);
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
    when(sessionRepository.findFirstBySetIdAndStudentIdAndStatusOrderByCreatedAtDesc(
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

  private FlashcardSet.Card card(String id, String front, String back, int order) {
    return FlashcardSet.Card.builder().id(id).frontContent(front).backContent(back).orderIndex(order).build();
  }
}
