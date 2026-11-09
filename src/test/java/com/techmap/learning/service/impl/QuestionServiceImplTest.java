package com.techmap.learning.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.techmap.learning.dto.request.BatchCreateQuestionsRequest;
import com.techmap.learning.dto.request.CreateQuestionRequest;
import com.techmap.learning.dto.request.ReorderQuestionsRequest;
import com.techmap.learning.dto.request.UpdateQuestionRequest;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.enums.QuestionType;
import com.techmap.learning.exception.AppException;
import com.techmap.learning.exception.ErrorCode;
import com.techmap.learning.repository.QuestionRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Write paths of {@link QuestionServiceImpl} must honour the same immutability rule as the quiz itself. */
class QuestionServiceImplTest {
  private static final String QUIZ_ID = "quiz-1";
  private static final String OWNER = "teacher";

  private final QuizRepository quizzes = mock(QuizRepository.class);
  private final QuestionRepository questions = mock(QuestionRepository.class);
  private final RoadmapAssetMutationGuard guard = mock(RoadmapAssetMutationGuard.class);
  private final QuestionServiceImpl service = new QuestionServiceImpl(quizzes, questions, guard,
      org.mockito.Mockito.mock(com.techmap.learning.mapper.QuizMapper.class));
  private Quiz quiz;

  /** One write operation under test, named for readable parameterised output. */
  private interface Write {
    void run(QuestionServiceImpl service, String teacherId);
  }

  private static CreateQuestionRequest newQuestion() {
    return CreateQuestionRequest.builder().questionText("Name the language")
        .questionType(QuestionType.SHORT_ANSWER).correctAnswer("Java").build();
  }

  static Stream<Arguments> writes() {
    return Stream.of(
        Arguments.of("createQuestion", (Write) (s, t) -> s.createQuestion(QUIZ_ID, newQuestion(), t)),
        Arguments.of("updateQuestion", (Write) (s, t) -> s.updateQuestion(QUIZ_ID, "q1",
            UpdateQuestionRequest.builder().questionText("Edited").build(), t)),
        Arguments.of("deleteQuestion", (Write) (s, t) -> s.deleteQuestion(QUIZ_ID, "q1", t)),
        Arguments.of("reorderQuestions", (Write) (s, t) -> s.reorderQuestions(QUIZ_ID,
            ReorderQuestionsRequest.builder().questionIds(List.of("q1")).build(), t)),
        Arguments.of("batchCreateQuestions", (Write) (s, t) -> s.batchCreateQuestions(QUIZ_ID,
            BatchCreateQuestionsRequest.builder().questions(List.of(newQuestion())).build(), t)));
  }

  @BeforeEach
  void setUp() {
    quiz = Quiz.builder().teacherId(OWNER).roadmapId("roadmap-1").title("Java").build();
    quiz.setId(QUIZ_ID);
    when(quizzes.findByIdAndNotDeleted(QUIZ_ID)).thenReturn(Optional.of(quiz));
    var existing = Question.builder().questionText("Original").questionType(QuestionType.SHORT_ANSWER)
        .correctAnswer("Java").orderIndex(1).build();
    existing.setId("q1");
    when(questions.findByIdAndQuizIdAndDeletedFalse("q1", QUIZ_ID)).thenReturn(Optional.of(existing));
    when(questions.findAllByIdInAndDeletedFalse(List.of("q1"))).thenReturn(List.of(existing));
    when(questions.save(any(Question.class))).thenAnswer(i -> i.getArgument(0));
    when(guard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, QUIZ_ID)).thenReturn(true);
  }

  @ParameterizedTest(name = "{0} is rejected when the quiz is immutable (Published or class placement)")
  @MethodSource("writes")
  void immutableQuizRejectsEveryWritePath(String name, Write write) {
    when(guard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, QUIZ_ID)).thenReturn(false);

    assertThatThrownBy(() -> write.run(service, OWNER))
        .isInstanceOfSatisfying(AppException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.LEARNING_ASSET_IMMUTABLE));

    verify(questions, never()).save(any(Question.class));
    verify(questions, never()).delete(any(Question.class));
    verify(questions, never()).saveAll(any());
    verify(quizzes, never()).save(any(Quiz.class));
  }

  @ParameterizedTest(name = "{0} is not blocked by the immutability guard on a free quiz")
  @MethodSource("writes")
  void freeQuizIsNotBlockedByTheGuard(String name, Write write) {
    try {
      write.run(service, OWNER);
    } catch (AppException e) {
      // Other business rules may still fire for the minimal fixtures; only the guard must not.
      assertThat(e.getErrorCode()).isNotEqualTo(ErrorCode.LEARNING_ASSET_IMMUTABLE);
    }
    verify(guard).isMutable(RoadmapActivityAttachment.AssetType.QUIZ, QUIZ_ID);
  }

  @ParameterizedTest(name = "{0}: a non-owner gets QUIZ_NOT_OWNED regardless of immutability")
  @MethodSource("writes")
  void nonOwnerIsRejectedBeforeTheGuardIsConsulted(String name, Write write) {
    when(guard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, QUIZ_ID)).thenReturn(false);

    assertThatThrownBy(() -> write.run(service, "someone-else"))
        .isInstanceOfSatisfying(AppException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.QUIZ_NOT_OWNED));

    verifyNoInteractions(guard);
  }

  @ParameterizedTest(name = "{0}: a published AI quiz keeps QUIZ_NOT_DRAFT")
  @MethodSource("writes")
  void publishedAiQuizKeepsItsOwnError(String name, Write write) {
    quiz.setKnowledgeCheckPublicationId("publication-1");
    when(guard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, QUIZ_ID)).thenReturn(false);

    assertThatThrownBy(() -> write.run(service, OWNER))
        .isInstanceOfSatisfying(AppException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.QUIZ_NOT_DRAFT));

    verifyNoInteractions(guard);
  }

  @Test
  void readsAreNotAffectedByImmutability() {
    when(guard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, QUIZ_ID)).thenReturn(false);
    when(questions.findByIdAndQuizIdAndDeletedFalse(eq("q1"), eq(QUIZ_ID)))
        .thenReturn(Optional.of(Question.builder().questionText("Original").questionType(QuestionType.SHORT_ANSWER)
            .correctAnswer("Java").build()));

    assertThatCode(() -> service.getQuestionById(QUIZ_ID, "q1", OWNER)).doesNotThrowAnyException();
    assertThatCode(() -> service.getQuestionsByQuizId(QUIZ_ID, OWNER)).doesNotThrowAnyException();

    verifyNoInteractions(guard);
  }
}
