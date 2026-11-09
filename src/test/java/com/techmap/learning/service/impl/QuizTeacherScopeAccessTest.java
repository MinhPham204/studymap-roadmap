package com.techmap.learning.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.dto.response.QuizAttemptResponse;
import com.techmap.learning.dto.response.QuizAttemptSummaryResponse;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.knowledgecheck.AiPublicationAccess;
import com.techmap.learning.mapper.QuizAttemptMapper;
import com.techmap.learning.repository.QuizAttemptRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.service.LearningRedoRequirementService;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * The original teacher endpoints (results, statistics, attempt list, attempt detail) are owner-only. They must not let
 * the quiz owner read attempts of a class that belongs to another teacher (B-P2-15).
 */
class QuizTeacherScopeAccessTest {
  private static final String OWNER = "owner";

  private final QuizRepository quizzes = mock(QuizRepository.class);
  private final QuizAttemptRepository attempts = mock(QuizAttemptRepository.class);
  private final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
  private final QuizAttemptServiceImpl service = new QuizAttemptServiceImpl(quizzes, attempts, new QuizAttemptMapper(),
      new AiPublicationAccess(mock(RoadMapRepository.class)), mock(MongoTemplate.class), allocations,
      mock(LearningRedoRequirementService.class), mock(com.techmap.roadmap.service.impl.VideoQuizGateService.class), mock(com.techmap.roadmap.service.impl.ResourceStudyService.class));
  private final List<QuizAttempt> stored = new ArrayList<>();

  private QuizAttempt attempt(String id, String student, String allocationId) {
    Quiz snapshot = Quiz.builder().title("Java").teacherId(OWNER).questions(List.of()).build();
    snapshot.setId("quiz");
    QuizAttempt attempt = QuizAttempt.builder().quizId("quiz").allocationId(allocationId).studentId(student)
        .studentName("Name " + student).attemptNumber(1).score(new BigDecimal("80")).quiz(snapshot)
        .startedAt(LocalDateTime.now().minusMinutes(10)).submittedAt(LocalDateTime.now().minusMinutes(5)).build();
    attempt.setId(id);
    stored.add(attempt);
    when(attempts.findByIdAndNotDeleted(id)).thenReturn(Optional.of(attempt));
    return attempt;
  }

  @BeforeEach
  void setUp() {
    Quiz quiz = Quiz.builder().title("Java").teacherId(OWNER).questions(List.of()).build();
    quiz.setId("quiz");
    when(quizzes.findById("quiz")).thenReturn(Optional.of(quiz));
    when(quizzes.findByIdAndNotDeleted("quiz")).thenReturn(Optional.of(quiz));
    when(attempts.findByQuizId(eq("quiz"), any(Pageable.class))).thenAnswer(i -> new PageImpl<>(new ArrayList<>(stored)));
    when(allocations.requireTeacherAllocation("alloc-mine", OWNER)).thenReturn(null);
    when(allocations.requireTeacherAllocation(eq("alloc-other"), anyString())).thenThrow(
        new com.techmap.shared.exception.AppException(com.techmap.shared.exception.ErrorCode.CANNOT_ACCESS_RESOURCE));
    attempt("self", "s-self", null);
    attempt("mine", "s-mine", "alloc-mine");
    attempt("other", "s-other", "alloc-other");
  }

  @Test
  void resultsExcludeAnotherTeachersClassButKeepSelfStudyAndOwnClasses() {
    List<QuizAttemptResponse> results = service.getQuizResults("quiz", OWNER);

    assertThat(results).extracting(QuizAttemptResponse::getStudentId).containsExactlyInAnyOrder("s-self", "s-mine");
  }

  @Test
  void statisticsCountOnlyTheAttemptsTheTeacherMaySee() {
    var statistics = service.getQuizStatistics("quiz", OWNER);

    assertThat(statistics.getTotalAttempts()).isEqualTo(2);
    assertThat(statistics.getUniqueStudents()).isEqualTo(2);
  }

  @Test
  void theAttemptListIsFilteredAndItsPageTotalsAreForTheVisibleAttemptsOnly() {
    var page = service.getQuizAttempts("quiz", OWNER, PageRequest.of(0, 10));

    assertThat(page.getTotalElements()).isEqualTo(2);
    assertThat(page.getContent()).extracting(QuizAttemptSummaryResponse::getStudentId)
        .containsExactlyInAnyOrder("s-self", "s-mine");

    var secondPage = service.getQuizAttempts("quiz", OWNER, PageRequest.of(1, 1));
    assertThat(secondPage.getTotalElements()).isEqualTo(2);
    assertThat(secondPage.getContent()).hasSize(1);
  }

  @Test
  void anAttemptOfAnotherTeachersClassCannotBeOpenedByIdEvenByTheQuizOwner() {
    assertThatThrownBy(() -> service.getAttemptById("other", OWNER, true)).isInstanceOfSatisfying(
        com.techmap.learning.exception.AppException.class,
        e -> assertThat(e.getErrorCode()).isEqualTo(com.techmap.learning.exception.ErrorCode.ACCESS_DENIED));
  }

  @Test
  void theOwnerStillOpensSelfStudyAndOwnClassAttempts() {
    assertThat(service.getAttemptById("self", OWNER, true).getStudentId()).isEqualTo("s-self");
    assertThat(service.getAttemptById("mine", OWNER, true).getStudentId()).isEqualTo("s-mine");
  }

  @Test
  void aStudentAlwaysOpensTheirOwnAttemptAndNobodyElsesAndNonOwnerTeachersAreRefused() {
    assertThat(service.getAttemptById("other", "s-other", false).getStudentId()).isEqualTo("s-other");
    assertThatThrownBy(() -> service.getAttemptById("self", "s-mine", false))
        .isInstanceOf(com.techmap.learning.exception.AppException.class);
    assertThatThrownBy(() -> service.getAttemptById("self", "another-teacher", true))
        .isInstanceOf(com.techmap.learning.exception.AppException.class);
  }
}
