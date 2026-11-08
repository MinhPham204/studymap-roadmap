package com.techmap.learning.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.dto.response.QuizAnalyticsResponse;
import com.techmap.learning.entity.AttemptAnswer;
import com.techmap.learning.entity.Option;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.enums.QuestionType;
import com.techmap.learning.repository.QuizRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

class QuizAnalyticsServiceTest {
  private static final String OWNER = "owner";
  private static final String CLASS_TEACHER = "class-teacher";
  private static final LocalDateTime T0 = LocalDateTime.of(2026, 11, 1, 8, 0);

  private final QuizRepository quizzes = mock(QuizRepository.class);
  private final MongoTemplate mongo = mock(MongoTemplate.class);
  private final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
  private final QuizAnalyticsService service = new QuizAnalyticsService(quizzes, mongo, allocations);
  private final List<QuizAttempt> stored = new ArrayList<>();

  private static Question question(String id, String text, String correct) {
    Question question = Question.builder().questionText(text).questionType(QuestionType.SHORT_ANSWER)
        .correctAnswer(correct).options(new ArrayList<>()).build();
    question.setId(id);
    return question;
  }

  private static ClassRoadmapAllocation allocation(String id, String classId, String roadmapId) {
    ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
    allocation.setId(id);
    allocation.setClassId(classId);
    allocation.setRoadmapId(roadmapId);
    return allocation;
  }

  /** answers: question ids answered correctly; a question not listed is treated as left blank. */
  private QuizAttempt attempt(String student, String allocationId, int number, int minutes, String score,
      List<Question> questions, String... correctlyAnswered) {
    Quiz snapshot = Quiz.builder().title("Java").questions(questions).build();
    List<AttemptAnswer> answers = new ArrayList<>();
    for (String id : correctlyAnswered) {
      Question q = questions.stream().filter(x -> x.getId().equals(id)).findFirst().orElseThrow();
      answers.add(AttemptAnswer.builder().question(q).isCorrect(true).build());
    }
    QuizAttempt attempt = QuizAttempt.builder().quizId("quiz").allocationId(allocationId).studentId(student)
        .studentName("Name " + student).attemptNumber(number).score(new BigDecimal(score)).quiz(snapshot)
        .answers(answers).submittedAt(T0.plusMinutes(minutes)).build();
    stored.add(attempt);
    return attempt;
  }

  @BeforeEach
  void setUp() {
    Quiz quiz = Quiz.builder().title("Java quiz").teacherId(OWNER).roadmapId("roadmap-1").questions(List.of()).build();
    quiz.setId("quiz");
    when(quizzes.findByIdAndNotDeleted("quiz")).thenReturn(Optional.of(quiz));
    when(mongo.find(any(Query.class), eq(QuizAttempt.class))).thenAnswer(i -> new ArrayList<>(stored));
    when(allocations.requireTeacherAllocation("alloc-A", OWNER)).thenReturn(allocation("alloc-A", "class-A", "roadmap-1"));
    when(allocations.requireTeacherAllocation("alloc-A", CLASS_TEACHER)).thenReturn(allocation("alloc-A", "class-A", "roadmap-1"));
    when(allocations.requireTeacherAllocation("alloc-B", OWNER)).thenReturn(allocation("alloc-B", "class-B", "roadmap-1"));
    when(allocations.requireTeacherAllocation("alloc-X", OWNER)).thenReturn(allocation("alloc-X", "class-X", "another-roadmap"));
    when(mongo.findById("alloc-A", ClassRoadmapAllocation.class)).thenReturn(allocation("alloc-A", "class-A", "roadmap-1"));
    when(mongo.findById("alloc-B", ClassRoadmapAllocation.class)).thenReturn(allocation("alloc-B", "class-B", "roadmap-1"));
  }

  @Test
  void aScopeNeverIncludesAttemptsOfAnotherAllocationOrSelfStudy() {
    List<Question> qs = List.of(question("q1", "One", "a"));
    attempt("s1", "alloc-A", 1, 1, "100", qs, "q1");
    attempt("s2", "alloc-B", 1, 2, "0", qs);
    attempt("s3", null, 1, 3, "50", qs);

    var forA = service.analyze("quiz", "alloc-A", CLASS_TEACHER);
    assertThat(forA.getStudents()).extracting(QuizAnalyticsResponse.StudentScore::getStudentId).containsExactly("s1");
    assertThat(forA.getSubmittedAttemptCount()).isEqualTo(1);
    assertThat(forA.getScope().getAllocationId()).isEqualTo("alloc-A");
    assertThat(forA.getScope().getClassId()).isEqualTo("class-A");

    var selfStudy = service.analyze("quiz", null, OWNER);
    assertThat(selfStudy.getStudents()).extracting(QuizAnalyticsResponse.StudentScore::getStudentId).containsExactly("s3");
    assertThat(selfStudy.getScope().getAllocationId()).isNull();
  }

  @Test
  void aStudentCountsOnceWithTheLatestSubmittedScore() {
    List<Question> qs = List.of(question("q1", "One", "a"));
    attempt("s1", "alloc-A", 1, 1, "40", qs);
    attempt("s1", "alloc-A", 2, 5, "80", qs, "q1");
    attempt("s2", "alloc-A", 1, 2, "60", qs, "q1");

    var result = service.analyze("quiz", "alloc-A", OWNER);

    assertThat(result.getStudentCount()).isEqualTo(2);
    assertThat(result.getSubmittedAttemptCount()).isEqualTo(3); // every submitted attempt
    assertThat(result.getStudents()).extracting(QuizAnalyticsResponse.StudentScore::getScore)
        .usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("80"), new BigDecimal("60"));
    assertThat(result.getAverageScore()).isEqualByComparingTo("70.00");
    assertThat(result.getRule().getStudentScore()).isEqualTo("LATEST_SUBMITTED_ATTEMPT");
  }

  @Test
  void aTieOnSubmissionTimeFallsBackToTheHigherAttemptNumber() {
    List<Question> qs = List.of(question("q1", "One", "a"));
    attempt("s1", "alloc-A", 1, 3, "10", qs);
    attempt("s1", "alloc-A", 2, 3, "90", qs);
    assertThat(service.analyze("quiz", "alloc-A", OWNER).getStudents().getFirst().getScore()).isEqualByComparingTo("90");
  }

  @Test
  void workThatWasNeverSubmittedIsNotAZeroAndNotCounted() {
    List<Question> qs = List.of(question("q1", "One", "a"));
    attempt("s1", "alloc-A", 1, 1, "100", qs, "q1");
    QuizAttempt inProgress = attempt("s2", "alloc-A", 1, 2, "0", qs);
    inProgress.setSubmittedAt(null);

    var result = service.analyze("quiz", "alloc-A", OWNER);

    assertThat(result.getStudentCount()).isEqualTo(1);
    assertThat(result.getAverageScore()).isEqualByComparingTo("100.00");
    assertThat(result.getSubmittedAttemptCount()).isEqualTo(1);
  }

  @Test
  void anEmptyScopeIsEmptyNotAnError() {
    var result = service.analyze("quiz", "alloc-A", OWNER);

    assertThat(result.getStudentCount()).isZero();
    assertThat(result.getSubmittedAttemptCount()).isZero();
    assertThat(result.getAverageScore()).isNull();
    assertThat(result.getStudents()).isEmpty();
    assertThat(result.getQuestions()).isEmpty();
  }

  @Test
  void aBlankAnswerCountsAsWrongAndTheDenominatorIsTheAttemptsThatHadTheQuestion() {
    List<Question> qs = List.of(question("q1", "One", "a"));
    attempt("s1", "alloc-A", 1, 1, "100", qs, "q1");
    attempt("s2", "alloc-A", 1, 2, "0", qs); // q1 left blank

    var stat = service.analyze("quiz", "alloc-A", OWNER).getQuestions().getFirst();

    assertThat(stat.getAttempts()).isEqualTo(2);
    assertThat(stat.getWrong()).isEqualTo(1);
    assertThat(stat.getWrongRate()).isEqualTo(0.5);
    assertThat(stat.getVariant()).isEqualTo(1);
  }

  @Test
  void aQuestionWhoseContentChangedBetweenAttemptsIsNotMerged() {
    attempt("s1", "alloc-A", 1, 1, "100", List.of(question("q1", "Old wording", "a")), "q1");
    attempt("s2", "alloc-A", 1, 2, "0", List.of(question("q1", "New wording", "b")));

    var questions = service.analyze("quiz", "alloc-A", OWNER).getQuestions();

    assertThat(questions).hasSize(2);
    assertThat(questions).extracting(QuizAnalyticsResponse.QuestionStat::getVariant).containsExactlyInAnyOrder(1, 2);
    assertThat(questions).allSatisfy(q -> assertThat(q.getAttempts()).isEqualTo(1));
    assertThat(questions).extracting(QuizAnalyticsResponse.QuestionStat::getQuestionText)
        .containsExactlyInAnyOrder("Old wording", "New wording");
  }

  @Test
  void anOptionQuestionWhoseCorrectOptionChangedIsAlsoSeparated() {
    Question first = question("q1", "Pick", null);
    first.setQuestionType(QuestionType.MULTIPLE_CHOICE);
    first.setOptions(new ArrayList<>(List.of(Option.builder().optionText("A").isCorrect(true).build(),
        Option.builder().optionText("B").isCorrect(false).build())));
    Question second = question("q1", "Pick", null);
    second.setQuestionType(QuestionType.MULTIPLE_CHOICE);
    second.setOptions(new ArrayList<>(List.of(Option.builder().optionText("A").isCorrect(false).build(),
        Option.builder().optionText("B").isCorrect(true).build())));
    attempt("s1", "alloc-A", 1, 1, "100", List.of(first), "q1");
    attempt("s2", "alloc-A", 1, 2, "100", List.of(second), "q1");

    assertThat(service.analyze("quiz", "alloc-A", OWNER).getQuestions()).hasSize(2);
  }

  @Test
  void questionsAreOrderedByWrongRateThenByTheNumberOfAttempts() {
    List<Question> qs = List.of(question("easy", "Easy", "a"), question("hard", "Hard", "a"), question("mid", "Mid", "a"));
    attempt("s1", "alloc-A", 1, 1, "33", qs, "easy");
    attempt("s2", "alloc-A", 1, 2, "33", qs, "easy");
    attempt("s3", "alloc-A", 1, 3, "33", qs, "easy", "mid");
    attempt("s4", "alloc-A", 1, 4, "33", qs, "easy", "mid");

    var ordered = service.analyze("quiz", "alloc-A", OWNER).getQuestions();

    assertThat(ordered).extracting(QuizAnalyticsResponse.QuestionStat::getQuestionId).containsExactly("hard", "mid", "easy");
    assertThat(ordered.getFirst().getWrongRate()).isEqualTo(1.0);
    assertThat(ordered.getLast().getWrongRate()).isEqualTo(0.0);
  }

  @Test
  void aTeacherWhoManagesTheClassButDidNotCreateTheQuizCanReadThatAllocation() {
    attempt("s1", "alloc-A", 1, 1, "100", List.of(question("q1", "One", "a")), "q1");
    var result = service.analyze("quiz", "alloc-A", CLASS_TEACHER);
    assertThat(result.getStudentCount()).isEqualTo(1);
  }

  @Test
  void aTeacherOfAnotherClassIsRejectedByTheAllocationCheck() {
    when(allocations.requireTeacherAllocation(eq("alloc-A"), eq("other-teacher"))).thenThrow(
        new com.techmap.shared.exception.AppException(com.techmap.shared.exception.ErrorCode.CANNOT_ACCESS_RESOURCE));
    assertThatThrownBy(() -> service.analyze("quiz", "alloc-A", "other-teacher"))
        .isInstanceOf(com.techmap.shared.exception.AppException.class);
  }

  @Test
  void anAllocationOfAnotherRoadmapIsRejected() {
    assertThatThrownBy(() -> service.analyze("quiz", "alloc-X", OWNER)).isInstanceOfSatisfying(
        com.techmap.shared.exception.AppException.class,
        e -> assertThat(e.getErrorCode()).isEqualTo(com.techmap.shared.exception.ErrorCode.CANNOT_ACCESS_RESOURCE));
  }

  @Test
  void aNonOwnerCannotReadTheSelfStudyScope() {
    assertThatThrownBy(() -> service.analyze("quiz", null, CLASS_TEACHER)).isInstanceOfSatisfying(
        com.techmap.shared.exception.AppException.class,
        e -> assertThat(e.getErrorCode()).isEqualTo(com.techmap.shared.exception.ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> service.analyze("quiz", "  ", CLASS_TEACHER)).isInstanceOf(com.techmap.shared.exception.AppException.class);
  }

  @Test
  void aMissingQuizIsNotFound() {
    when(quizzes.findByIdAndNotDeleted(anyString())).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.analyze("ghost", null, OWNER)).isInstanceOfSatisfying(
        com.techmap.learning.exception.AppException.class,
        e -> assertThat(e.getErrorCode()).isEqualTo(com.techmap.learning.exception.ErrorCode.QUIZ_NOT_FOUND));
  }

  @Test
  void theOwnerSeesEveryScopeWithItsAttemptCountAndTheClassId() {
    List<Question> qs = List.of(question("q1", "One", "a"));
    attempt("s1", "alloc-A", 1, 1, "100", qs, "q1");
    attempt("s2", "alloc-A", 1, 2, "100", qs, "q1");
    attempt("s3", "alloc-B", 1, 3, "0", qs);
    attempt("s4", null, 1, 4, "50", qs);

    var scopes = service.analyze("quiz", "alloc-A", OWNER).getAvailableScopes();

    assertThat(scopes).hasSize(3);
    assertThat(scopes).anySatisfy(s -> {
      assertThat(s.getAllocationId()).isEqualTo("alloc-A");
      assertThat(s.getClassId()).isEqualTo("class-A");
      assertThat(s.getSubmittedAttempts()).isEqualTo(2);
    });
    assertThat(scopes).anySatisfy(s -> assertThat(s.getAllocationId()).isEqualTo("alloc-B"));
    assertThat(scopes).anySatisfy(s -> {
      assertThat(s.getAllocationId()).isNull();
      assertThat(s.getSubmittedAttempts()).isEqualTo(1);
    });
  }

  @Test
  void theOwnerIsNotToldAboutAnotherTeachersClassNotEvenItsAttemptCount() {
    when(allocations.requireTeacherAllocation("alloc-Z", OWNER)).thenThrow(
        new com.techmap.shared.exception.AppException(com.techmap.shared.exception.ErrorCode.CANNOT_ACCESS_RESOURCE));
    List<Question> qs = List.of(question("q1", "One", "a"));
    attempt("s1", "alloc-A", 1, 1, "100", qs, "q1");
    attempt("s9", "alloc-Z", 1, 2, "100", qs, "q1");
    attempt("s9", "alloc-Z", 2, 3, "100", qs, "q1");

    var scopes = service.analyze("quiz", "alloc-A", OWNER).getAvailableScopes();

    assertThat(scopes).extracting(QuizAnalyticsResponse.AvailableScope::getAllocationId).containsExactly("alloc-A");
  }

  @Test
  void aClassTeacherWhoDidNotCreateTheQuizSeesOnlyTheScopeTheyAskedFor() {
    List<Question> qs = List.of(question("q1", "One", "a"));
    attempt("s1", "alloc-A", 1, 1, "100", qs, "q1");
    attempt("s3", "alloc-B", 1, 3, "0", qs);

    var scopes = service.analyze("quiz", "alloc-A", CLASS_TEACHER).getAvailableScopes();

    assertThat(scopes).singleElement().satisfies(s -> {
      assertThat(s.getAllocationId()).isEqualTo("alloc-A");
      assertThat(s.getSubmittedAttempts()).isEqualTo(1);
    });
  }

  @Test
  void theResponseCarriesNoPassFailOrPassRate() throws Exception {
    attempt("s1", "alloc-A", 1, 1, "100", List.of(question("q1", "One", "a")), "q1");

    String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(service.analyze("quiz", "alloc-A", OWNER));

    assertThat(json.toLowerCase()).doesNotContain("passed", "passrate", "passcount", "failcount", "ispassed");
  }
}
