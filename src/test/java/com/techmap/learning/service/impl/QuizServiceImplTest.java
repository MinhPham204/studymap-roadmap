package com.techmap.learning.service.impl;

import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.QuizFilterParams;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.dto.response.QuizListResponse;
import com.techmap.learning.dto.response.enums.EStatusTakeQuiz;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Option;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassActivityPlacementService;
import com.techmap.learning.exception.AppException;
import com.techmap.learning.exception.ErrorCode;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import com.techmap.learning.service.AssetDuplicateRequestService;
import com.techmap.learning.mapper.QuizMapper;
import com.techmap.learning.repository.QuizAttemptRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuizServiceImplTest {

  @BeforeEach
  void allowMutableAssetsByDefault() {
    org.mockito.Mockito.lenient().when(assetMutationGuard.isMutable(any(), org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(true);
    org.mockito.Mockito.lenient().when(duplicateRequests.reserve(any(), any(), any(), any(), any()))
        .thenReturn(new AssetDuplicateRequestService.Reservation("reservation", null));
  }

  @Mock
  private QuizRepository quizRepository;

  @Mock
  private QuizAttemptRepository quizAttemptRepository;

  @Mock
  private QuizMapper quizMapper;

  @Mock
  private RoadMapRepository roadMapRepository;

  @Mock
  private ClassRoadmapAllocationService classRoadmapAllocationService;

  @Mock
  private ClassActivityPlacementService classActivityPlacementService;

  @Mock
  private RoadmapVersionService roadmapVersionService;

  @Mock
  private RoadmapAssetMutationGuard assetMutationGuard;

  @Mock
  private com.techmap.learning.repository.QuestionRepository questionRepository;
  @Mock
  private AssetDuplicateRequestService duplicateRequests;

  @InjectMocks
  private QuizServiceImpl quizService;

  /** Quiz-level writes of a quiz attached to Published or a class placement must be refused untouched. */
  @Test
  void immutableQuizRejectsUpdateDeleteAndVisibilityChange() {
    Quiz quiz = Quiz.builder().teacherId("teacher-1").title("In class").roadmapId("roadmap-1").visible(false).build();
    quiz.setId("quiz-locked");
    when(quizRepository.findById("quiz-locked")).thenReturn(Optional.of(quiz));
    when(quizRepository.findByIdAndNotDeleted("quiz-locked")).thenReturn(Optional.of(quiz));
    when(assetMutationGuard.isMutable(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ, "quiz-locked"))
        .thenReturn(false);
    java.util.Map<String, org.junit.jupiter.api.function.Executable> writes = new java.util.LinkedHashMap<>();
    writes.put("updateQuiz", () -> quizService.updateQuiz("quiz-locked",
        com.techmap.learning.dto.request.UpdateQuizRequest.builder().title("Changed").build(), "teacher-1"));
    writes.put("deleteQuiz", () -> quizService.deleteQuiz("quiz-locked", "teacher-1"));
    writes.put("toggleVisibility", () -> quizService.toggleVisibility("quiz-locked", true, "teacher-1"));

    writes.forEach((name, write) -> assertThatThrownBy(write::execute)
        .as(name)
        .isInstanceOfSatisfying(com.techmap.learning.exception.AppException.class,
            e -> assertThat(e.getErrorCode())
                .isEqualTo(com.techmap.learning.exception.ErrorCode.LEARNING_ASSET_IMMUTABLE)));

    verify(quizRepository, never()).save(any(Quiz.class));
    assertThat(quiz.getTitle()).isEqualTo("In class");
    assertThat(quiz.getDeleted()).isNotEqualTo(true);
  }

  @Test
  void createQuiz_enrichesRoadmapNameUsingLocalRoadmapLookup() {
    String teacherId = "teacher-1";
    String roadmapId = "roadmap-1";

    CreateQuizRequest request = CreateQuizRequest.builder()
        .title("Java Basics Quiz")
        .roadmapId(roadmapId)
        .build();

    RoadMap roadMap = RoadMap.builder()
        .ownerId(teacherId)
        .name("Java Roadmap")
        .build();
    roadMap.setId(roadmapId);

    Quiz mappedQuiz = Quiz.builder()
        .title("Java Basics Quiz")
        .roadmapId(roadmapId)
        .build();

    QuizDetailResponse mappedResponse = QuizDetailResponse.builder()
        .id("quiz-1")
        .roadmapId(roadmapId)
        .build();

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadMap));
    when(quizMapper.toEntity(request)).thenReturn(mappedQuiz);
    when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> {
      Quiz savedQuiz = invocation.getArgument(0);
      savedQuiz.setId("quiz-1");
      return savedQuiz;
    });
    when(quizMapper.toDetailResponse(any(Quiz.class))).thenReturn(mappedResponse);

    QuizDetailResponse result = quizService.createQuiz(request, teacherId);

    ArgumentCaptor<Quiz> captor = ArgumentCaptor.forClass(Quiz.class);
    verify(quizRepository).save(captor.capture());
    assertThat(captor.getValue().getTeacherId()).isEqualTo(teacherId);
    assertThat(result.getRoadmapName()).isEqualTo("Java Roadmap");
    verify(roadMapRepository, times(2)).findByIdAndIsDeletedFalse(roadmapId);
  }

  @Test
  void newQuizDefaultsToPassingScoreEightyAndUnlimitedAttempts() {
    when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> invocation.getArgument(0));
    when(quizMapper.toDetailResponse(any(Quiz.class))).thenReturn(QuizDetailResponse.builder().build());

    quizService.createDraftQuiz(CreateQuizRequest.builder().title("Draft quiz").build(), "teacher-1");

    ArgumentCaptor<Quiz> captor = ArgumentCaptor.forClass(Quiz.class);
    verify(quizRepository).save(captor.capture());
    assertThat(captor.getValue().getPassingScore()).isEqualTo(80);
    assertThat(captor.getValue().getMaxAttempts()).isNull();
  }

  @Test
  void newQuizKeepsExplicitPassingScoreAndUsesUnlimitedAttempts() {
    when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> invocation.getArgument(0));
    when(quizMapper.toDetailResponse(any(Quiz.class))).thenReturn(QuizDetailResponse.builder().build());

    quizService.createDraftQuiz(CreateQuizRequest.builder().title("Configured quiz")
        .passingScore(65).maxAttempts(3).build(), "teacher-1");

    ArgumentCaptor<Quiz> captor = ArgumentCaptor.forClass(Quiz.class);
    verify(quizRepository).save(captor.capture());
    assertThat(captor.getValue().getPassingScore()).isEqualTo(65);
    assertThat(captor.getValue().getMaxAttempts()).isNull();
  }

  @Test
  void quizSettingsAcceptBoundaryPassingScoresAndRejectInvalidLimits() {
    var validator = jakarta.validation.Validation.buildDefaultValidatorFactory().getValidator();
    var boundary = CreateQuizRequest.builder().title("Boundary quiz").passingScore(0).maxAttempts(1).build();
    var tooHigh = CreateQuizRequest.builder().title("Invalid quiz").passingScore(101).maxAttempts(1).build();
    var invalidAttempts = CreateQuizRequest.builder().title("Invalid attempts").passingScore(100).maxAttempts(0).build();

    assertThat(validator.validate(boundary)).isEmpty();
    assertThat(validator.validate(tooHigh)).anySatisfy(violation ->
        assertThat(violation.getPropertyPath().toString()).isEqualTo("passingScore"));
    assertThat(validator.validate(invalidAttempts)).anySatisfy(violation ->
        assertThat(violation.getPropertyPath().toString()).isEqualTo("maxAttempts"));
  }

  @Test
  void createLibraryQuizListsAnUnattachedAssetWithoutLearnerVisibility() {
    when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> {
      Quiz saved = invocation.getArgument(0); saved.setId("library-quiz"); return saved;
    });
    when(quizMapper.toDetailResponse(any(Quiz.class))).thenReturn(QuizDetailResponse.builder().id("library-quiz").build());

    quizService.createLibraryQuiz("Library quiz", "Description", null, null, "teacher-1");

    ArgumentCaptor<Quiz> captor = ArgumentCaptor.forClass(Quiz.class);
    verify(quizRepository).save(captor.capture());
    assertThat(captor.getValue().getLibraryListed()).isTrue();
    assertThat(captor.getValue().getRoadmapId()).isNull();
    assertThat(captor.getValue().getNodeId()).isNull();
    assertThat(captor.getValue().getVisible()).isFalse();
    assertThat(captor.getValue().getDurationMinutes()).isEqualTo(20);
    assertThat(captor.getValue().getMaxAttempts()).isNull();
    assertThat(captor.getValue().getPassingScore()).isEqualTo(80);
    verifyNoInteractions(roadMapRepository);
  }

  @Test
  void getAvailableQuizzes_usesLocalRoadmapAccessAndMarksContinueStatus() {
    String studentId = "student-1";
    String roadmapId = "roadmap-1";
    Pageable pageable = PageRequest.of(0, 10, Sort.by("title").ascending());

    RoadMap roadMap = RoadMap.builder()
        .name("Backend Roadmap")
        .nodes(List.of(Node.builder().nodeId("node-1").label("Node 1").build()))
        .build();
    roadMap.setId(roadmapId);

    Quiz quiz = Quiz.builder()
        .title("REST Quiz")
        .roadmapId(roadmapId)
        .visible(true)
        .startDate(LocalDateTime.now().minusDays(1))
        .endDate(LocalDateTime.now().plusDays(1))
        .build();
    quiz.setId("quiz-1");

    QuizDetailResponse detailResponse = QuizDetailResponse.builder()
        .id("quiz-1")
        .roadmapId(roadmapId)
        .build();

    when(roadMapRepository.findByPermissions_UserIdAndIsDeletedFalse(studentId)).thenReturn(List.of(roadMap));
    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadMap));
    when(quizRepository.findByRoadmapIdInAndDeletedFalseAndVisibleTrue(List.of(roadmapId)))
        .thenReturn(List.of(quiz));
    when(quizRepository.findByNodeIdInAndDeletedFalseAndVisibleTrue(List.of("node-1")))
        .thenReturn(List.of());
    when(quizMapper.toDetailResponse(quiz)).thenReturn(detailResponse);
    when(roadMapRepository.findAllById(anyIterable())).thenReturn(List.of(roadMap));
    when(quizAttemptRepository.findQuizIdsWithInProgressAttempt(List.of("quiz-1"), studentId))
        .thenReturn(List.of("quiz-1"));

    QuizListResponse result = quizService.getAvailableQuizzes(studentId, roadmapId, null, pageable);

    assertThat(result.getData()).hasSize(1);
    assertThat(result.getData().getFirst().getRoadmapName()).isEqualTo("Backend Roadmap");
    assertThat(result.getData().getFirst().getStatusTakeQuiz()).isEqualTo(EStatusTakeQuiz.CONTINUE);
    assertThat(result.getTotalElements()).isEqualTo(1);
  }

  @Test
  void getAvailableQuizzesForClassUsesCurrentPublishedRoadmapInsteadOfAllocationVersionPin() {
    String studentId = "student-1";
    String roadmapId = "roadmap-1";
    String allocationId = "allocation-1";
    Pageable pageable = PageRequest.of(0, 10);
    var published = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
        .roadmapId(roadmapId).publishEventId("event-2").name("Current roadmap")
        .nodes(List.of(Node.builder().nodeId("current-node").label("Current node").build())).build();
    when(classRoadmapAllocationService.requireLearnerAllocationForRoadmap(allocationId, roadmapId, studentId))
        .thenReturn(ClassRoadmapAllocation.builder().id(allocationId).roadmapId(roadmapId).roadmapVersionId(null).build());
    when(roadmapVersionService.getCurrent(roadmapId)).thenReturn(published);
    when(classRoadmapAllocationService.requireLearnerAllocationForRoadmap(allocationId, roadmapId, studentId))
        .thenReturn(ClassRoadmapAllocation.builder().id(allocationId).classId("class-1").roadmapId(roadmapId).build());
    when(classActivityPlacementService.listForLearner("class-1", allocationId, studentId)).thenReturn(List.of());

    QuizListResponse result = quizService.getAvailableQuizzes(studentId, roadmapId, null, allocationId, pageable);

    assertThat(result.getData()).isEmpty();
    verify(roadmapVersionService, times(2)).getCurrent(roadmapId);
    verify(roadmapVersionService, never()).getVersion(eq(roadmapId), any());
  }

  @Test
  void personalQuizStatusKeepsTheHighestCompletedAttemptScore() {
    String studentId = "student-1";
    RoadMap roadmap = RoadMap.builder().name("Roadmap")
        .nodes(List.of(Node.builder().nodeId("node-1").label("Node 1").build())).build();
    roadmap.setId("roadmap-1");
    Quiz quiz = Quiz.builder().title("Quiz").roadmapId("roadmap-1").nodeId("node-1")
        .visible(true).maxAttempts(5).startDate(LocalDateTime.now().minusDays(1))
        .endDate(LocalDateTime.now().plusDays(1)).build();
    quiz.setId("quiz-1");
    QuizDetailResponse response = QuizDetailResponse.builder().id("quiz-1").maxAttempts(5).build();
    when(roadMapRepository.findByPermissions_UserIdAndIsDeletedFalse(studentId)).thenReturn(List.of(roadmap));
    when(quizRepository.findByRoadmapIdInAndDeletedFalseAndVisibleTrue(List.of("roadmap-1"))).thenReturn(List.of(quiz));
    when(quizRepository.findByNodeIdInAndDeletedFalseAndVisibleTrue(List.of("node-1"))).thenReturn(List.of());
    when(quizMapper.toDetailResponse(quiz)).thenReturn(response);
    when(roadMapRepository.findAllById(anyIterable())).thenReturn(List.of(roadmap));
    when(quizAttemptRepository.findQuizIdsWithInProgressAttempt(List.of("quiz-1"), studentId)).thenReturn(List.of());
    when(quizAttemptRepository.findSubmittedAttemptsWithScoreForQuizIds(List.of("quiz-1"), studentId))
        .thenReturn(List.of(
            QuizAttempt.builder().quizId("quiz-1").score(new java.math.BigDecimal("60")).isPassed(true).build(),
            QuizAttempt.builder().quizId("quiz-1").score(new java.math.BigDecimal("90")).isPassed(true).build(),
            QuizAttempt.builder().quizId("quiz-1").score(new java.math.BigDecimal("70")).isPassed(true).build()));

    List<QuizDetailResponse> results = quizService.getVisibleQuizzesByNode("node-1", studentId);

    assertThat(results).hasSize(1);
    assertThat(results.getFirst().getUserStatus().getHighestScore()).isEqualByComparingTo("90");
    assertThat(results.getFirst().getUserStatus().getAttemptsCount()).isEqualTo(3);
    assertThat(results.getFirst().getUserStatus().getAttemptsLeft()).isEqualTo(2);
  }

  @Test
  void studentCanListPublishedNodeQuizFromPublicRoadmapWithoutAllocation() {
    String studentId = "student-1";
    String roadmapId = "roadmap-1";
    RoadMap roadmap = RoadMap.builder().ownerId("teacher-1").scope(EAccessStatusRoadmap.PUBLIC).build();
    roadmap.setId(roadmapId);
    var attachment = com.techmap.roadmap.entity.RoadmapActivityAttachment.builder()
        .logicalActivityId("activity-1").scope(com.techmap.roadmap.entity.RoadmapActivityAttachment.Scope.NODE)
        .nodeId("node-1").assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ)
        .assetId("quiz-1").build();
    var published = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
        .roadmapId(roadmapId).name("Public roadmap")
        .nodes(List.of(Node.builder().nodeId("node-1").label("Node 1").build()))
        .attachments(List.of(attachment)).build();
    Quiz quiz = Quiz.builder().title("Published quiz").build();
    quiz.setId("quiz-1");
    QuizDetailResponse detail = QuizDetailResponse.builder().id("quiz-1").title("Published quiz").build();
    when(roadMapRepository.findByPermissions_UserIdAndIsDeletedFalse(studentId)).thenReturn(List.of());
    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadmap));
    when(roadmapVersionService.getCurrent(roadmapId)).thenReturn(published);
    when(quizRepository.findByIdAndNotDeleted("quiz-1")).thenReturn(Optional.of(quiz));
    when(quizMapper.toDetailResponse(quiz)).thenReturn(detail);
    when(quizAttemptRepository.findQuizIdsWithInProgressAttempt(List.of("quiz-1"), studentId)).thenReturn(List.of());
    when(quizAttemptRepository.findSubmittedAttemptsForQuizIds(List.of("quiz-1"), studentId)).thenReturn(List.of());

    var result = quizService.getVisibleQuizzesByNode("node-1", studentId, roadmapId, null, null);

    assertThat(result).extracting(QuizDetailResponse::getId).containsExactly("quiz-1");
    assertThat(result.getFirst().getRoadmapName()).isEqualTo("Public roadmap");
  }

  @Test
  void studentCanListPublishedNodeQuizWithValidAllocation() {
    String studentId = "student-1";
    String roadmapId = "roadmap-1";
    String allocationId = "allocation-1";
    var allocation = ClassRoadmapAllocation.builder().id(allocationId).classId("class-1").roadmapId(roadmapId).build();
    var attachment = com.techmap.roadmap.entity.RoadmapActivityAttachment.builder()
        .logicalActivityId("activity-1").scope(com.techmap.roadmap.entity.RoadmapActivityAttachment.Scope.NODE)
        .nodeId("node-1").assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ)
        .assetId("quiz-1").build();
    var published = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
        .roadmapId(roadmapId).name("Allocated roadmap")
        .nodes(List.of(Node.builder().nodeId("node-1").label("Node 1").build()))
        .attachments(List.of(attachment)).build();
    Quiz quiz = Quiz.builder().title("Published quiz").build();
    quiz.setId("quiz-1");
    when(classRoadmapAllocationService.requireLearnerAllocationForRoadmap(allocationId, roadmapId, studentId))
        .thenReturn(allocation);
    when(roadmapVersionService.getCurrent(roadmapId)).thenReturn(published);
    when(classActivityPlacementService.listForLearner("class-1", allocationId, studentId)).thenReturn(List.of());
    when(quizRepository.findByIdAndNotDeleted("quiz-1")).thenReturn(Optional.of(quiz));
    when(quizMapper.toDetailResponse(quiz)).thenReturn(QuizDetailResponse.builder().id("quiz-1").build());
    when(quizAttemptRepository.findQuizIdsWithInProgressAttempt(List.of("quiz-1"), studentId)).thenReturn(List.of());
    when(quizAttemptRepository.findSubmittedAttemptsForQuizIds(List.of("quiz-1"), studentId)).thenReturn(List.of());

    var result = quizService.getVisibleQuizzesByNode("node-1", studentId, roadmapId, allocationId, null);

    assertThat(result).extracting(QuizDetailResponse::getId).containsExactly("quiz-1");
    verify(classRoadmapAllocationService, times(2))
        .requireLearnerAllocationForRoadmap(allocationId, roadmapId, studentId);
  }

  @Test
  void classLearnerGetsQuizOnlyWhenItIsAttachedToCurrentPublishedRoadmap() {
    String studentId = "student-1";
    String roadmapId = "roadmap-1";
    String allocationId = "allocation-1";
    Pageable pageable = PageRequest.of(0, 10);
    var attachment = com.techmap.roadmap.entity.RoadmapActivityAttachment.builder()
        .logicalActivityId("activity-1").scope(com.techmap.roadmap.entity.RoadmapActivityAttachment.Scope.NODE)
        .nodeId("node-1").assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ)
        .assetId("quiz-draft-asset").build();
    var published = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
        .roadmapId(roadmapId).publishEventId("event-2").name("Current roadmap")
        .nodes(List.of(Node.builder().nodeId("node-1").label("Node 1").build()))
        .attachments(List.of(attachment)).build();
    Quiz quiz = Quiz.builder().title("Draft quiz").teacherId("teacher-1").visible(false).build();
    quiz.setId("quiz-draft-asset");
    when(classRoadmapAllocationService.requireLearnerAllocationForRoadmap(allocationId, roadmapId, studentId))
        .thenReturn(ClassRoadmapAllocation.builder().id(allocationId).classId("class-1").roadmapId(roadmapId).build());
    when(roadmapVersionService.getCurrent(roadmapId)).thenReturn(published);
    when(quizRepository.findByIdAndNotDeleted("quiz-draft-asset")).thenReturn(Optional.of(quiz));
    when(classActivityPlacementService.listForLearner("class-1", allocationId, studentId)).thenReturn(List.of());
    QuizDetailResponse detail = QuizDetailResponse.builder().id(quiz.getId()).title(quiz.getTitle()).build();
    when(quizMapper.toDetailResponse(quiz)).thenReturn(detail);
    when(roadMapRepository.findAllById(anyIterable())).thenReturn(List.of());
    when(quizAttemptRepository.findQuizIdsWithInProgressAttempt(List.of(quiz.getId()), studentId)).thenReturn(List.of());

    QuizListResponse result = quizService.getAvailableQuizzes(studentId, roadmapId, "node-1", allocationId, pageable);

    assertThat(result.getData()).extracting(QuizDetailResponse::getId).containsExactly(quiz.getId());
    verify(quizRepository).findByIdAndNotDeleted(quiz.getId());
    verify(quizRepository, never()).findByRoadmapIdInAndDeletedFalseAndVisibleTrue(any());
  }

  @Test
  void classLearnerGetsRoadmapLevelPlacementWithoutNodeIdentity() {
    String studentId = "student-1";
    String roadmapId = "roadmap-1";
    String allocationId = "allocation-1";
    Pageable pageable = PageRequest.of(0, 10);
    var allocation = ClassRoadmapAllocation.builder().id(allocationId).classId("class-1").roadmapId(roadmapId).build();
    var published = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
        .roadmapId(roadmapId).publishEventId("event-2").name("Current roadmap").nodes(List.of()).build();
    var placement = com.techmap.classes.ClassActivityPlacement.builder().id("placement-1").allocationId(allocationId)
        .scope(com.techmap.roadmap.entity.RoadmapActivityAttachment.Scope.ROADMAP)
        .assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ)
        .assetId("class-quiz").logicalActivityId("logical-roadmap-quiz").active(true).build();
    Quiz quiz = Quiz.builder().title("Class quiz").teacherId("teacher-1").visible(false).build();
    quiz.setId("class-quiz");
    when(classRoadmapAllocationService.requireLearnerAllocationForRoadmap(allocationId, roadmapId, studentId)).thenReturn(allocation);
    when(roadmapVersionService.getCurrent(roadmapId)).thenReturn(published);
    when(classActivityPlacementService.listForLearner("class-1", allocationId, studentId)).thenReturn(List.of(placement));
    when(quizRepository.findByIdAndNotDeleted("class-quiz")).thenReturn(Optional.of(quiz));
    when(quizMapper.toDetailResponse(quiz)).thenReturn(QuizDetailResponse.builder().id("class-quiz").title("Class quiz").build());
    when(roadMapRepository.findAllById(anyIterable())).thenReturn(List.of());
    when(quizAttemptRepository.findQuizIdsWithInProgressAttempt(List.of("class-quiz"), studentId)).thenReturn(List.of());

    QuizListResponse result = quizService.getAvailableQuizzes(studentId, roadmapId, null, allocationId, pageable);

    assertThat(result.getData()).extracting(QuizDetailResponse::getId).containsExactly("class-quiz");
    assertThat(quiz.getRoadmapId()).isEqualTo(roadmapId);
    assertThat(quiz.getNodeId()).isNull();
  }

  @Test
  void duplicateQuizCreatesIndependentQuestionsAndOptionsWithoutRoadmapPlacement() {
    // Older quiz: the question exists only in the embedded list (no Question record) -> embedded list is the fallback source.
    Question question = Question.builder().questionText("Question").orderIndex(0).options(List.of(
        Option.builder().optionText("Correct").isCorrect(true).orderIndex(0).build())).build();
    question.setId("old-question");
    question.getOptions().getFirst().setId("old-option");
    Quiz source = Quiz.builder().title("Source").teacherId("teacher-1").roadmapId("roadmap-1")
        .nodeId("node-1").visible(true).questions(List.of(question)).build();
    source.setId("quiz-source");
    when(quizRepository.findByIdAndNotDeleted("quiz-source")).thenReturn(Optional.of(source));
    when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> {
      Quiz saved = invocation.getArgument(0);
      if (saved.getId() == null) saved.setId("quiz-copy");
      return saved;
    });
    when(questionRepository.save(any(Question.class))).thenAnswer(invocation -> {
      Question saved = invocation.getArgument(0);
      if (saved.getId() == null) saved.setId("copy-question");
      return saved;
    });
    when(quizMapper.toDetailResponse(any(Quiz.class))).thenReturn(QuizDetailResponse.builder().title("Copied").build());

    QuizDetailResponse result = quizService.duplicateQuiz("quiz-source",
        new com.techmap.learning.dto.request.DuplicateContentRequest("Copied", "duplicate-request"), "teacher-1");

    ArgumentCaptor<Quiz> captor = ArgumentCaptor.forClass(Quiz.class);
    verify(quizRepository, times(2)).save(captor.capture()); // empty copy first (to get an id), then with its questions
    Quiz copy = captor.getAllValues().getLast();
    assertThat(result.getTitle()).isEqualTo("Copied");
    assertThat(copy.getId()).isEqualTo("quiz-copy");
    assertThat(copy.getRoadmapId()).isNull();
    assertThat(copy.getNodeId()).isNull();
    assertThat(copy.getVisible()).isFalse();
    assertThat(copy.getQuestions()).singleElement().satisfies(copiedQuestion -> {
      assertThat(copiedQuestion.getId()).isEqualTo("copy-question").isNotEqualTo("old-question");
      assertThat(copiedQuestion.getQuizId()).isEqualTo("quiz-copy");
      assertThat(copiedQuestion.getOptions()).singleElement().satisfies(copiedOption ->
          assertThat(copiedOption.getId()).isNotNull().isNotEqualTo("old-option"));
    });
    // the question exists as its own record, which is what the question endpoints read
    ArgumentCaptor<Question> records = ArgumentCaptor.forClass(Question.class);
    verify(questionRepository).save(records.capture());
    assertThat(records.getValue().getQuizId()).isEqualTo("quiz-copy");
  }

  @Test
  void duplicateQuizCopiesQuestionRecordsAndPointsTheCorrectAnswerAtTheCopiedOption() {
    Option goneOption = Option.builder().optionText("Gone").isCorrect(false).orderIndex(3).build();
    goneOption.setDeleted(true);
    Question stored = Question.builder().questionText("Pick one").questionType(com.techmap.learning.enums.QuestionType.MULTIPLE_CHOICE)
        .points(2).orderIndex(1).explanation("Because").correctAnswer("opt-b").options(List.of(
            Option.builder().optionText("A").isCorrect(false).orderIndex(1).build(),
            Option.builder().optionText("B").isCorrect(true).orderIndex(2).build(),
            goneOption)).build();
    stored.setId("q-stored");
    stored.getOptions().get(0).setId("opt-a");
    stored.getOptions().get(1).setId("opt-b");
    stored.getOptions().get(2).setId("opt-gone");
    Quiz source = Quiz.builder().title("Source").teacherId("teacher-1").visible(true).questions(List.of()).build();
    source.setId("quiz-source");
    when(quizRepository.findByIdAndNotDeleted("quiz-source")).thenReturn(Optional.of(source));
    when(questionRepository.findByQuizIdAndDeletedFalse("quiz-source")).thenReturn(List.of(stored));
    when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> {
      Quiz saved = invocation.getArgument(0);
      if (saved.getId() == null) saved.setId("quiz-copy");
      return saved;
    });
    when(questionRepository.save(any(Question.class))).thenAnswer(invocation -> {
      Question saved = invocation.getArgument(0);
      if (saved.getId() == null) saved.setId("copy-q1");
      return saved;
    });
    when(quizMapper.toDetailResponse(any(Quiz.class))).thenReturn(QuizDetailResponse.builder().build());

    quizService.duplicateQuiz("quiz-source", new com.techmap.learning.dto.request.DuplicateContentRequest("Copy", "request-1"), "teacher-1");

    ArgumentCaptor<Question> records = ArgumentCaptor.forClass(Question.class);
    verify(questionRepository).save(records.capture());
    Question copied = records.getValue();
    assertThat(copied.getQuestionText()).isEqualTo("Pick one");
    assertThat(copied.getPoints()).isEqualTo(2);
    assertThat(copied.getExplanation()).isEqualTo("Because");
    assertThat(copied.getOptions()).hasSize(2); // the deleted option is not copied
    assertThat(copied.getOptions()).extracting(Option::getId).doesNotContain("opt-a", "opt-b", "opt-gone").doesNotContainNull();
    Option copiedB = copied.getOptions().stream().filter(o -> "B".equals(o.getOptionText())).findFirst().orElseThrow();
    assertThat(copied.getCorrectAnswer()).isEqualTo(copiedB.getId()).isNotEqualTo("opt-b");
    // the source is only read
    assertThat(stored.getCorrectAnswer()).isEqualTo("opt-b");
    assertThat(stored.getOptions()).extracting(Option::getId).containsExactly("opt-a", "opt-b", "opt-gone");
    verify(quizRepository, never()).save(source);
    verify(questionRepository, never()).save(stored);
  }

  @Test
  void duplicateQuizFallsBackToEmbeddedQuestionsAndSkipsDeletedOnes() {
    Question kept = Question.builder().questionText("Kept").orderIndex(1).options(List.of()).build();
    Question removed = Question.builder().questionText("Removed").orderIndex(2).options(List.of()).build();
    removed.setDeleted(true);
    Quiz source = Quiz.builder().title("Source").teacherId("teacher-1").questions(List.of(kept, removed)).build();
    source.setId("quiz-source");
    when(quizRepository.findByIdAndNotDeleted("quiz-source")).thenReturn(Optional.of(source));
    when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> {
      Quiz saved = invocation.getArgument(0);
      if (saved.getId() == null) saved.setId("quiz-copy");
      return saved;
    });
    when(questionRepository.save(any(Question.class))).thenAnswer(invocation -> invocation.getArgument(0));
    when(quizMapper.toDetailResponse(any(Quiz.class))).thenReturn(QuizDetailResponse.builder().build());

    quizService.duplicateQuiz("quiz-source", new com.techmap.learning.dto.request.DuplicateContentRequest("Copy", "request-1"), "teacher-1");

    ArgumentCaptor<Question> records = ArgumentCaptor.forClass(Question.class);
    verify(questionRepository).save(records.capture());
    assertThat(records.getValue().getQuestionText()).isEqualTo("Kept");
  }

  @Test
  void createQuiz_rejectsNodeOutsideRoadmap() {
    String teacherId = "teacher-1";
    String roadmapId = "roadmap-1";

    CreateQuizRequest request = CreateQuizRequest.builder()
        .title("Java Basics Quiz")
        .roadmapId(roadmapId)
        .nodeId("node-outside")
        .build();

    RoadMap roadMap = RoadMap.builder()
        .ownerId(teacherId)
        .name("Java Roadmap")
        .nodes(List.of(Node.builder().nodeId("node-1").label("Node 1").build()))
        .build();
    roadMap.setId(roadmapId);

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadMap));
    assertThatThrownBy(() -> quizService.createQuiz(request, teacherId))
        .isInstanceOf(AppException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.QUIZ_NODE_NOT_FOUND);

    verify(quizRepository, never()).save(any(Quiz.class));
  }

  @Test
  void getMyQuizzes_usesRepositoryLevelFiltersIncludingRoadmap() {
    String teacherId = "teacher-1";
    String roadmapId = "roadmap-1";
    Pageable pageable = PageRequest.of(0, 10, Sort.by("createdAt").descending());
    Quiz quiz = Quiz.builder()
        .title("REST Quiz")
        .roadmapId(roadmapId)
        .teacherId(teacherId)
        .visible(true)
        .build();
    quiz.setId("quiz-1");

    QuizDetailResponse detailResponse = QuizDetailResponse.builder()
        .id("quiz-1")
        .roadmapId(roadmapId)
        .build();

    RoadMap roadMap = RoadMap.builder()
        .ownerId(teacherId)
        .name("Backend Roadmap")
        .build();
    roadMap.setId(roadmapId);

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadMap));
    when(quizRepository.findByRoadmapIdInAndDeletedFalse(List.of(roadmapId)))
        .thenReturn(List.of(quiz));
    when(quizMapper.toDetailResponse(quiz)).thenReturn(detailResponse);
    when(roadMapRepository.findAllById(anyIterable())).thenReturn(List.of());

    QuizListResponse result = quizService.getMyQuizzes(
        teacherId,
        QuizFilterParams.builder()
            .roadmapId(roadmapId)
            .visible(true)
            .search("REST")
            .build(),
        pageable);

    assertThat(result.getData()).hasSize(1);
    verify(quizRepository).findByRoadmapIdInAndDeletedFalse(List.of(roadmapId));
    verify(quizRepository, times(0)).findByTeacherIdAndDeletedFalse(teacherId);
  }
}
