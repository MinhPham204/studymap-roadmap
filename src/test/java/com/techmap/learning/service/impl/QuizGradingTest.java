package com.techmap.learning.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.dto.request.AnswerSubmission;
import com.techmap.learning.dto.request.SubmitQuizRequest;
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
 * Characterises how a legacy (non-AI) quiz is graded today: MCQ, True/False and Short Answer, blank, wrong and foreign
 * answers. It documents the equal-share scoring on a 100-point scale; it does not assert a pass threshold because that
 * threshold is not an agreed rule (D01 is OPEN).
 */
class QuizGradingTest {
  private final QuizRepository quizzes = mock(QuizRepository.class);
  private final QuizAttemptRepository attempts = mock(QuizAttemptRepository.class);
  private final QuizAttemptServiceImpl service = new QuizAttemptServiceImpl(quizzes, attempts, new QuizAttemptMapper(),
      new AiPublicationAccess(mock(RoadMapRepository.class)), mock(MongoTemplate.class),
      mock(ClassRoadmapAllocationService.class), mock(LearningRedoRequirementService.class),
      mock(com.techmap.roadmap.service.impl.VideoQuizGateService.class), mock(com.techmap.roadmap.service.impl.ResourceStudyService.class));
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

  private void submit(AnswerSubmission... answers) {
    service.submitAttempt("attempt", SubmitQuizRequest.builder().answers(List.of(answers)).build(), "student");
  }

  @Test
  void allCorrectScoresTheFullHundred() {
    submit(choice("mcq", "mcq-b"), choice("tf", "tf-true"), text("sa", "  JAVA "));
    assertThat(attempt.getScore()).isEqualByComparingTo("100");
  }

  @Test
  void eachQuestionIsAnEqualShareOfOneHundred() {
    submit(choice("mcq", "mcq-b"), choice("tf", "tf-false"), text("sa", "Java"));
    assertThat(attempt.getScore()).isEqualByComparingTo("66.66");
  }

  @Test
  void aWrongOptionAndAWrongTextAreIncorrect() {
    submit(choice("mcq", "mcq-a"), choice("tf", "tf-false"), text("sa", "Kotlin"));
    assertThat(attempt.getScore()).isEqualByComparingTo("0");
    assertThat(attempt.getAnswers()).allSatisfy(answer -> assertThat(answer.getIsCorrect()).isFalse());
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
  void anOptionThatBelongsToAnotherQuestionIsNotCorrect() {
    submit(choice("mcq", "tf-true"));
    assertThat(attempt.getScore()).isEqualByComparingTo("0");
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
  void anAnswerForAQuestionOutsideTheQuizIsIgnored() {
    submit(choice("mcq", "mcq-b"), choice("not-in-this-quiz", "mcq-b"));
    assertThat(attempt.getScore()).isEqualByComparingTo("33.33");
    assertThat(attempt.getAnswers()).hasSize(1);
  }
}
