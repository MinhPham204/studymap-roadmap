package com.techmap.learning.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.dto.request.AnswerSubmission;
import com.techmap.learning.dto.request.SubmitQuizRequest;
import com.techmap.learning.entity.AttemptAnswer;
import com.techmap.learning.entity.Option;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.enums.QuestionType;
import com.techmap.learning.knowledgecheck.AiPublicationAccess;
import com.techmap.learning.mapper.QuizAttemptMapper;
import com.techmap.learning.repository.QuizAttemptRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.service.LearningRedoRequirementService;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Covers weighted quiz grading, blank answers, foreign identifiers and the fixed attempt threshold snapshot.
 */
class QuizGradingTest {
  private final QuizRepository quizzes = mock(QuizRepository.class);
  private final QuizAttemptRepository attempts = mock(QuizAttemptRepository.class);
  private final com.techmap.learning.service.QuizAiGradingClient ai = mock(com.techmap.learning.service.QuizAiGradingClient.class);
  private final com.techmap.roadmap.service.PaymentRestClient payment = mock(com.techmap.roadmap.service.PaymentRestClient.class);
  private final QuizAttemptServiceImpl service = new QuizAttemptServiceImpl(quizzes, attempts, new QuizAttemptMapper(),
      new AiPublicationAccess(mock(RoadMapRepository.class)), mock(MongoTemplate.class),
      mock(ClassRoadmapAllocationService.class), mock(LearningRedoRequirementService.class),
      mock(com.techmap.roadmap.service.impl.VideoQuizGateService.class), mock(com.techmap.roadmap.service.impl.ResourceStudyService.class), ai, payment);
  private QuizAttempt attempt;

  private static Question question(String id, QuestionType type, String correctAnswer, Option... options) {
    Question question = Question.builder().questionText("Q " + id).questionType(type).points(1)
        .correctAnswer(correctAnswer).options(new ArrayList<>(List.of(options))).build();
    question.setId(id);
    return question;
  }

  private static Option option(String id, boolean correct) {
    Option option = Option.builder().optionText("Option " + id).isCorrect(correct).build();
    option.setId(id);
    return option;
  }

  @BeforeEach
  void setUp() {
    Quiz quiz = Quiz.builder().title("Legacy quiz").teacherId("teacher").roadmapId("r").visible(true).questions(List.of(
        question("mcq", QuestionType.MULTIPLE_CHOICE, null, option("mcq-a", false), option("mcq-b", true)),
        question("tf", QuestionType.TRUE_FALSE, null, option("tf-true", true), option("tf-false", false)),
        question("sa", QuestionType.SHORT_ANSWER, "Java"))).build();
    quiz.setId("quiz");
    attempt = QuizAttempt.builder().quizId("quiz").studentId("student").quiz(quiz).startedAt(LocalDateTime.now().minusSeconds(5)).build();
    attempt.setId("attempt");
    when(attempts.findByIdAndNotDeleted("attempt")).thenReturn(Optional.of(attempt));
    when(attempts.save(any(QuizAttempt.class))).thenAnswer(i -> i.getArgument(0));
  }

  private static AnswerSubmission choice(String questionId, String optionId) {
    return AnswerSubmission.builder().questionId(questionId).selectedOptionId(optionId).build();
  }

  private static AnswerSubmission text(String questionId, String value) {
    return AnswerSubmission.builder().questionId(questionId).textAnswer(value).build();
  }

  private com.techmap.learning.dto.response.QuizAttemptResponse submit(AnswerSubmission... answers) {
    return service.submitAttempt("attempt", SubmitQuizRequest.builder().answers(List.of(answers)).build(), "student");
  }

  @Test
  void allCorrectScoresTheFullHundred() {
    submit(choice("mcq", "mcq-b"), choice("tf", "tf-true"), text("sa", "  JAVA "));
    assertThat(attempt.getScore()).isEqualByComparingTo("100");
    org.mockito.Mockito.verify(ai, org.mockito.Mockito.never()).grade(any());
  }

  @Test
  void eachQuestionIsAnEqualShareOfOneHundred() {
    submit(choice("mcq", "mcq-b"), choice("tf", "tf-false"), text("sa", "Java"));
    assertThat(attempt.getScore()).isEqualByComparingTo("66.67");
  }

  @Test
  void aWrongOptionAndAWrongTextAreIncorrect() {
    attempt.getQuiz().getQuestions().get(2).setPoints(3);
    when(ai.grade(any())).thenAnswer(invocation -> new java.util.ArrayList<>(List.of(
        new com.techmap.learning.service.QuizAiGradingClient.GradeResult("sa", false, "That claim is incorrect."))));
    when(ai.creditPerQuestion()).thenReturn(1L);
    when(payment.hasCreditsForQuizAiGrading("student", 1L)).thenReturn(true);
    var response = submit(choice("mcq", "mcq-a"), choice("tf", "tf-false"), text("sa", "Kotlin"));
    assertThat(attempt.getScore()).isEqualByComparingTo("0");
    assertThat(attempt.getAnswers()).allSatisfy(answer -> assertThat(answer.getIsCorrect()).isFalse());
    AttemptAnswer shortAnswer = attempt.getAnswers().stream()
        .filter(answer -> "sa".equals(answer.getQuestion().getId())).findFirst().orElseThrow();
    assertThat(shortAnswer.getEarnedPoints()).isEqualByComparingTo("0");
    assertThat(shortAnswer.getAiFeedback()).isEqualTo("That claim is incorrect.");
    var answerResponse = response.getAnswers().stream()
        .filter(answer -> "sa".equals(answer.getQuestionId())).findFirst().orElseThrow();
    assertThat(answerResponse.getAiFeedback()).isEqualTo("That claim is incorrect.");
    assertThat(answerResponse.getEarnedPoints()).isEqualByComparingTo("0");
  }

  @Test
  void blankAnswersAndUnansweredQuestionsEarnNothingButStillCountInTheTotal() {
    submit(choice("mcq", null), text("sa", "   "));
    assertThat(attempt.getScore()).isEqualByComparingTo("0");

    attempt.setSubmittedAt(null);
    attempt.setAnswers(new ArrayList<>());
    submit(choice("mcq", "mcq-b")); // tf and sa were never answered
    assertThat(attempt.getScore()).isEqualByComparingTo("33.33");
  }

  @Test
  void anOptionThatBelongsToAnotherQuestionIsRejected() {
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> submit(choice("mcq", "tf-true")))
        .isInstanceOf(com.techmap.learning.exception.AppException.class);
    assertThat(attempt.getSubmittedAt()).isNull();
  }

  @Test
  void repeatingTheSameQuestionIsRejectedSoOneCorrectAnswerCannotBeCountedManyTimes() {
    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            submit(choice("mcq", "mcq-b"), choice("mcq", "mcq-b"), choice("mcq", "mcq-b")))
        .isInstanceOfSatisfying(com.techmap.learning.exception.AppException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(com.techmap.learning.exception.ErrorCode.INVALID_REQUEST));
    assertThat(attempt.getSubmittedAt()).isNull();
    assertThat(attempt.getScore()).isNull();
    org.mockito.Mockito.verify(attempts, org.mockito.Mockito.never()).save(any(QuizAttempt.class));
  }

  @Test
  void anAnswerForAQuestionOutsideTheQuizIsRejected() {
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> submit(choice("mcq", "mcq-b"), choice("not-in-this-quiz", "mcq-b")))
        .isInstanceOf(com.techmap.learning.exception.AppException.class);
    assertThat(attempt.getSubmittedAt()).isNull();
  }

  @Test
  void questionPointsWeightTheFinalScore() {
    attempt.getQuiz().getQuestions().get(0).setPoints(3);
    submit(choice("mcq", "mcq-b"));
    assertThat(attempt.getScore()).isEqualByComparingTo("60.00");
    assertThat(attempt.getAnswers()).hasSize(3);
    assertThat(attempt.getAnswers().get(0).getMaxPoints()).isEqualTo(3);
  }

  @Test
  void lateSubmitGradesTheLastAutosaveAndUsesTheQuizDeadlineTimestamp() {
    attempt.getQuiz().setDurationMinutes(1);
    attempt.setStartedAt(LocalDateTime.now().minusMinutes(2));
    attempt.setSavedAnswersJson(new QuizAttemptMapper().toJson(java.util.Map.of("mcq",
        com.techmap.learning.dto.response.AnswerPayloadResponse.builder().questionId("mcq").selectedOptionId("mcq-b").build())));

    submit(choice("mcq", "mcq-a"));

    assertThat(attempt.getAnswersSubmittedAt()).isEqualTo(attempt.getStartedAt().plusMinutes(1));
    assertThat(attempt.getScore()).isEqualByComparingTo("33.33");
    assertThat(attempt.getAnswers().stream().filter(a -> "mcq".equals(a.getQuestion().getId())).findFirst().orElseThrow().getIsCorrect()).isTrue();
  }

  @Test
  void aiGradedShortAnswerConsumesOneCreditAfterAValidResult() {
    attempt.getQuiz().getQuestions().get(2).setPoints(3);
    when(ai.grade(any())).thenReturn(List.of(new com.techmap.learning.service.QuizAiGradingClient.GradeResult(
        "sa", true, "You correctly explained the concept. You could add one more detail.")));
    when(ai.creditPerQuestion()).thenReturn(1L);
    when(payment.hasCreditsForQuizAiGrading("student", 1L)).thenReturn(true);
    var response = submit(text("sa", "A JVM language"));
    org.mockito.Mockito.verify(payment).hasCreditsForQuizAiGrading("student", 1L);
    org.mockito.Mockito.verify(payment).consumeQuizAiGrading(org.mockito.ArgumentMatchers.eq("student"),
        org.mockito.ArgumentMatchers.eq(1L), org.mockito.ArgumentMatchers.contains("attempt/question/sa"));
    AttemptAnswer shortAnswer = attempt.getAnswers().stream()
        .filter(answer -> "sa".equals(answer.getQuestion().getId())).findFirst().orElseThrow();
    assertThat(shortAnswer.getIsCorrect()).isTrue();
    assertThat(shortAnswer.getEarnedPoints()).isEqualByComparingTo("3");
    assertThat(shortAnswer.getAiFeedback())
        .isEqualTo("You correctly explained the concept. You could add one more detail.");
    var answerResponse = response.getAnswers().stream()
        .filter(answer -> "sa".equals(answer.getQuestionId())).findFirst().orElseThrow();
    assertThat(answerResponse.getEarnedPoints()).isEqualByComparingTo("3");
    assertThat(answerResponse.getAiFeedback())
        .isEqualTo("You correctly explained the concept. You could add one more detail.");
  }

  @Test
  void paymentFailureKeepsValidAiGradePendingAndRetryUsesTheSameIdempotencyReference() {
    when(ai.grade(any())).thenReturn(List.of(new com.techmap.learning.service.QuizAiGradingClient.GradeResult("sa", true, "Equivalent.")));
    when(ai.creditPerQuestion()).thenReturn(1L);
    when(payment.hasCreditsForQuizAiGrading("student", 1L)).thenReturn(true);
    org.mockito.Mockito.doThrow(new IllegalStateException("payment unavailable")).doNothing()
        .when(payment).consumeQuizAiGrading(org.mockito.ArgumentMatchers.eq("student"), org.mockito.ArgumentMatchers.eq(1L), any());

    service.submitAttempt("attempt", SubmitQuizRequest.builder().answers(List.of(text("sa", "A JVM language"))).build(), "student");
    assertThat(attempt.getSubmittedAt()).isNull();
    assertThat(attempt.getScore()).isNull();
    assertThat(attempt.getGradingStatus()).isEqualTo("CREDIT_PENDING");
    assertThat(attempt.getAnswers().stream().filter(a -> "sa".equals(a.getQuestion().getId())).findFirst().orElseThrow().getAnswerStatus())
        .isEqualTo("CREDIT_PENDING");

    service.submitAttempt("attempt", SubmitQuizRequest.builder().answers(List.of(text("sa", "ignored on retry"))).build(), "student");
    assertThat(attempt.getSubmittedAt()).isNotNull();
    assertThat(attempt.getScore()).isEqualByComparingTo("33.33");
    org.mockito.Mockito.verify(payment, org.mockito.Mockito.times(2)).consumeQuizAiGrading(
        org.mockito.ArgumentMatchers.eq("student"), org.mockito.ArgumentMatchers.eq(1L), org.mockito.ArgumentMatchers.contains("attempt/question/sa"));
    org.mockito.Mockito.verify(ai, org.mockito.Mockito.times(1)).grade(any());
  }

  @Test
  void insufficientCreditsDoesNotCallAiAndLeavesAttemptPendingForRetry() {
    when(ai.creditPerQuestion()).thenReturn(1L);
    when(payment.hasCreditsForQuizAiGrading("student", 1L)).thenReturn(false);

    service.submitAttempt("attempt", SubmitQuizRequest.builder().answers(List.of(text("sa", "A JVM language"))).build(), "student");

    assertThat(attempt.getSubmittedAt()).isNull();
    assertThat(attempt.getScore()).isNull();
    assertThat(attempt.getGradingStatus()).isEqualTo("CREDIT_PENDING");
    assertThat(attempt.getAnswers().stream().filter(a -> "sa".equals(a.getQuestion().getId())).findFirst().orElseThrow().getAnswerStatus())
        .isEqualTo("PENDING_AI");
    org.mockito.Mockito.verify(ai, org.mockito.Mockito.never()).grade(any());
    org.mockito.Mockito.verify(payment, org.mockito.Mockito.never()).consumeQuizAiGrading(any(), org.mockito.ArgumentMatchers.anyLong(), any());
  }

  @Test
  void moreThanFiftyAiAnswersAreGradedInSupportedBatches() {
    List<Question> questions = new java.util.ArrayList<>();
    List<AnswerSubmission> answers = new java.util.ArrayList<>();
    for (int i = 0; i < 51; i++) {
      String id = "sa-" + i;
      questions.add(question(id, QuestionType.SHORT_ANSWER, "Reference"));
      answers.add(text(id, "Equivalent response"));
    }
    attempt.getQuiz().setQuestions(questions);
    when(ai.creditPerQuestion()).thenReturn(1L);
    when(payment.hasCreditsForQuizAiGrading("student", 51L)).thenReturn(true);
    when(ai.grade(any())).thenAnswer(invocation -> {
      List<com.techmap.learning.service.QuizAiGradingClient.GradeItem> batch = invocation.getArgument(0);
      return batch.stream().map(item -> new com.techmap.learning.service.QuizAiGradingClient.GradeResult(
          item.questionId(), true, "Equivalent meaning.")).toList();
    });

    service.submitAttempt("attempt", SubmitQuizRequest.builder().answers(answers).build(), "student");

    assertThat(attempt.getScore()).isEqualByComparingTo("100.00");
    org.mockito.Mockito.verify(ai, org.mockito.Mockito.times(2)).grade(any());
    org.mockito.Mockito.verify(payment, org.mockito.Mockito.times(51)).consumeQuizAiGrading(
        org.mockito.ArgumentMatchers.eq("student"), org.mockito.ArgumentMatchers.eq(1L), any());
  }

  @Test
  void partialAiResponseRetriesOnlyTheQuestionWithoutAValidResult() {
    Question first = question("sa-1", QuestionType.SHORT_ANSWER, "Reference one");
    Question second = question("sa-2", QuestionType.SHORT_ANSWER, "Reference two");
    attempt.getQuiz().setQuestions(List.of(first, second));
    when(ai.creditPerQuestion()).thenReturn(1L);
    when(payment.hasCreditsForQuizAiGrading("student", 2L)).thenReturn(true);
    when(payment.hasCreditsForQuizAiGrading("student", 1L)).thenReturn(true);
    when(ai.grade(any()))
        .thenReturn(List.of(new com.techmap.learning.service.QuizAiGradingClient.GradeResult("sa-1", true, "Correct.")))
        .thenReturn(List.of(new com.techmap.learning.service.QuizAiGradingClient.GradeResult("sa-2", true, "Correct.")));

    service.submitAttempt("attempt", SubmitQuizRequest.builder().answers(List.of(
        text("sa-1", "Equivalent one"), text("sa-2", "Equivalent two"))).build(), "student");
    assertThat(attempt.getSubmittedAt()).isNull();
    assertThat(attempt.getAnswers().stream().filter(a -> "sa-2".equals(a.getQuestion().getId())).findFirst().orElseThrow().getAnswerStatus())
        .isEqualTo("PENDING_AI");

    service.submitAttempt("attempt", SubmitQuizRequest.builder().answers(List.of()).build(), "student");

    assertThat(attempt.getScore()).isEqualByComparingTo("100.00");
    org.mockito.ArgumentCaptor<List<com.techmap.learning.service.QuizAiGradingClient.GradeItem>> batches =
        org.mockito.ArgumentCaptor.forClass(List.class);
    org.mockito.Mockito.verify(ai, org.mockito.Mockito.times(2)).grade(batches.capture());
    assertThat(batches.getAllValues().get(1)).extracting(
        com.techmap.learning.service.QuizAiGradingClient.GradeItem::questionId).containsExactly("sa-2");
  }
}
