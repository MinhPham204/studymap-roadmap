package com.techmap.learning.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.techmap.classes.ClassActivityPlacementService;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.dto.request.CreateOptionRequest;
import com.techmap.learning.dto.request.CreateQuestionRequest;
import com.techmap.learning.dto.request.DuplicateContentRequest;
import com.techmap.learning.dto.request.ReorderQuestionsRequest;
import com.techmap.learning.dto.request.UpdateQuestionRequest;
import com.techmap.learning.dto.response.QuestionResponse;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.enums.QuestionType;
import com.techmap.learning.mapper.QuizMapper;
import com.techmap.learning.repository.QuestionRepository;
import com.techmap.learning.repository.QuizAttemptRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Duplicating a quiz and then editing the copy through the real question service. The repositories are small in-memory
 * fakes so that the Question collection and the quiz's embedded question list can drift apart, as they did before the fix.
 */
class QuizDuplicateRoundTripTest {
  private static final String TEACHER = "teacher-1";

  private final Map<String, Quiz> quizStore = new LinkedHashMap<>();
  private final Map<String, Question> questionStore = new LinkedHashMap<>();
  private final AtomicInteger ids = new AtomicInteger();
  private final QuizRepository quizRepository = mock(QuizRepository.class);
  private final QuestionRepository questionRepository = mock(QuestionRepository.class);
  private final RoadmapAssetMutationGuard guard = mock(RoadmapAssetMutationGuard.class);
  private QuizServiceImpl quizService;
  private QuestionServiceImpl questionService;

  @BeforeEach
  void setUp() {
    when(guard.isMutable(any(), anyString())).thenReturn(true);
    when(quizRepository.save(any(Quiz.class))).thenAnswer(i -> {
      Quiz quiz = i.getArgument(0);
      if (quiz.getId() == null) quiz.setId("quiz-" + ids.incrementAndGet());
      quizStore.put(quiz.getId(), quiz);
      return quiz;
    });
    when(quizRepository.findByIdAndNotDeleted(anyString()))
        .thenAnswer(i -> Optional.ofNullable(quizStore.get((String) i.getArgument(0))));
    when(questionRepository.save(any(Question.class))).thenAnswer(i -> store(i.getArgument(0)));
    when(questionRepository.saveAll(any())).thenAnswer(i -> {
      Iterable<Question> all = i.getArgument(0);
      all.forEach(this::store);
      return all;
    });
    when(questionRepository.findByQuizIdAndDeletedFalse(anyString())).thenAnswer(i -> liveQuestions(i.getArgument(0)));
    when(questionRepository.findMaxOrderIndexByQuizId(anyString())).thenAnswer(i -> liveQuestions(i.getArgument(0)).stream()
        .map(Question::getOrderIndex).filter(o -> o != null).max(Integer::compare).orElse(null));
    when(questionRepository.findByIdAndQuizIdAndDeletedFalse(anyString(), anyString())).thenAnswer(i -> liveQuestions(i.getArgument(1))
        .stream().filter(q -> q.getId().equals(i.getArgument(0))).findFirst());
    when(questionRepository.findAllByIdInAndDeletedFalse(anyList())).thenAnswer(i -> {
      List<String> wanted = i.getArgument(0);
      return questionStore.values().stream().filter(q -> wanted.contains(q.getId()) && !Boolean.TRUE.equals(q.getDeleted())).toList();
    });
    com.techmap.learning.service.AssetDuplicateRequestService duplicateRequests = mock(com.techmap.learning.service.AssetDuplicateRequestService.class);
    when(duplicateRequests.reserve(any(), any(), any(), any(), any()))
        .thenReturn(new com.techmap.learning.service.AssetDuplicateRequestService.Reservation("reservation", null));
    QuizMapper mapper = mock(QuizMapper.class);
    when(mapper.toDetailResponse(any(Quiz.class))).thenAnswer(i -> QuizDetailResponse.builder().id(((Quiz) i.getArgument(0)).getId()).build());
    quizService = new QuizServiceImpl(quizRepository, mock(QuizAttemptRepository.class), mapper, mock(RoadMapRepository.class),
        mock(IProfileGrpcClient.class), mock(ClassRoadmapAllocationService.class), mock(ClassActivityPlacementService.class),
        mock(RoadmapVersionService.class), guard, questionRepository, duplicateRequests);
    questionService = new QuestionServiceImpl(quizRepository, questionRepository, guard, mapper);
  }

  private Question store(Question question) {
    if (question.getId() == null) question.setId("question-" + ids.incrementAndGet());
    questionStore.put(question.getId(), question);
    return question;
  }

  private List<Question> liveQuestions(String quizId) {
    return questionStore.values().stream().filter(q -> quizId.equals(q.getQuizId()) && !Boolean.TRUE.equals(q.getDeleted()))
        .sorted(Comparator.comparing(q -> q.getOrderIndex() == null ? 0 : q.getOrderIndex())).toList();
  }

  private List<String> texts(String quizId) {
    return questionService.getQuestionsByQuizId(quizId, TEACHER).stream().map(QuestionResponse::getQuestionText).toList();
  }

  private Quiz sourceQuizWithTwoQuestionsCreatedLikeTheEditorDoes() {
    Quiz source = Quiz.builder().title("Source").teacherId(TEACHER).roadmapId("roadmap-1").nodeId("node-1").visible(true)
        .questions(new java.util.ArrayList<>()).build();
    quizRepository.save(source);
    questionService.createQuestion(source.getId(), CreateQuestionRequest.builder().questionText("Pick one")
        .questionType(QuestionType.MULTIPLE_CHOICE).points(2).options(List.of(
            CreateOptionRequest.builder().optionText("A").isCorrect(false).orderIndex(1).build(),
            CreateOptionRequest.builder().optionText("B").isCorrect(true).orderIndex(2).build())).build(), TEACHER);
    questionService.createQuestion(source.getId(), CreateQuestionRequest.builder().questionText("Name the language")
        .questionType(QuestionType.SHORT_ANSWER).correctAnswer("Java").build(), TEACHER);
    return source;
  }

  @Test
  void aCopyCanBeListedEditedAndExtendedWithoutLosingItsQuestionsOrTouchingTheSource() {
    Quiz source = sourceQuizWithTwoQuestionsCreatedLikeTheEditorDoes();
    assertThat(texts(source.getId())).containsExactly("Pick one", "Name the language");

    String copyId = quizService.duplicateQuiz(source.getId(), new DuplicateContentRequest("Copy", "request-1"), TEACHER).getId();

    // the question endpoints see the copied questions (this is what returned an empty list and 404 before the fix)
    assertThat(texts(copyId)).containsExactly("Pick one", "Name the language");
    assertThat(quizStore.get(copyId).getQuestions()).hasSize(2);

    // edit one copied question
    String firstCopyQuestion = questionService.getQuestionsByQuizId(copyId, TEACHER).getFirst().getId();
    questionService.updateQuestion(copyId, firstCopyQuestion, UpdateQuestionRequest.builder().questionText("Pick one (edited)").build(), TEACHER);
    assertThat(texts(copyId)).containsExactly("Pick one (edited)", "Name the language");

    // add, then remove, then reorder on the copy: the other copied questions must survive each write
    String added = questionService.createQuestion(copyId, CreateQuestionRequest.builder().questionText("Extra")
        .questionType(QuestionType.SHORT_ANSWER).correctAnswer("x").build(), TEACHER).getId();
    assertThat(texts(copyId)).containsExactly("Pick one (edited)", "Name the language", "Extra");
    assertThat(quizStore.get(copyId).getQuestions()).hasSize(3);

    questionService.deleteQuestion(copyId, added, TEACHER);
    assertThat(texts(copyId)).containsExactly("Pick one (edited)", "Name the language");

    List<String> ids = questionService.getQuestionsByQuizId(copyId, TEACHER).stream().map(QuestionResponse::getId).toList();
    questionService.reorderQuestions(copyId, ReorderQuestionsRequest.builder().questionIds(List.of(ids.get(1), ids.get(0))).build(), TEACHER);
    assertThat(texts(copyId)).containsExactly("Name the language", "Pick one (edited)");
    assertThat(quizStore.get(copyId).getQuestions()).hasSize(2);

    // the source never changed
    assertThat(texts(source.getId())).containsExactly("Pick one", "Name the language");
    assertThat(quizStore.get(source.getId()).getQuestions()).hasSize(2);
    assertThat(questionStore.values().stream().filter(q -> source.getId().equals(q.getQuizId()))).hasSize(2);
  }

  @Test
  void aCopyOfAnImmutableQuizIsEditableEvenThoughTheSourceIsNot() {
    Quiz source = sourceQuizWithTwoQuestionsCreatedLikeTheEditorDoes();
    when(guard.isMutable(any(), anyString())).thenAnswer(i -> !source.getId().equals(i.getArgument(1)));

    assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> questionService.createQuestion(source.getId(),
        CreateQuestionRequest.builder().questionText("Nope").questionType(QuestionType.SHORT_ANSWER).correctAnswer("x").build(), TEACHER)))
        .isInstanceOf(com.techmap.learning.exception.AppException.class);

    String copyId = quizService.duplicateQuiz(source.getId(), new DuplicateContentRequest("Copy", "request-1"), TEACHER).getId();
    questionService.createQuestion(copyId, CreateQuestionRequest.builder().questionText("Fine on the copy")
        .questionType(QuestionType.SHORT_ANSWER).correctAnswer("x").build(), TEACHER);

    assertThat(texts(copyId)).containsExactly("Pick one", "Name the language", "Fine on the copy");
    assertThat(texts(source.getId())).containsExactly("Pick one", "Name the language");
  }
}
