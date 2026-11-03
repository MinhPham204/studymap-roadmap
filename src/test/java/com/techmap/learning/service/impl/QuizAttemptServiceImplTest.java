package com.techmap.learning.service.impl;

import com.techmap.learning.dto.response.QuizAttemptStatusResponse;
import com.techmap.learning.dto.response.GetQuizAttemptActiveResponse;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.entity.LearningRedoRequirement;
import com.techmap.learning.mapper.QuizAttemptMapper;
import com.techmap.learning.service.LearningRedoRequirementService;
import com.techmap.learning.repository.QuizAttemptRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassActivityPlacement;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.argThat;

@ExtendWith(MockitoExtension.class)
class QuizAttemptServiceImplTest {

  @Mock
  private QuizRepository quizRepository;

  @Mock
  private QuizAttemptRepository quizAttemptRepository;

  @Mock
  private QuizAttemptMapper quizAttemptMapper;

  @Mock
  private MongoTemplate mongoTemplate;

  @Mock
  private ClassRoadmapAllocationService allocations;

  @Mock
  private LearningRedoRequirementService redoRequirements;

  @InjectMocks
  private QuizAttemptServiceImpl quizAttemptService;

  @Test
  void startAttemptWithQuestions_returnsExistingAttemptWhenOneIsStillActive() {
    String quizId = "quiz-1";
    String studentId = "student-1";

    Quiz quiz = Quiz.builder()
        .title("Algorithms Quiz")
        .visible(true)
        .durationMinutes(30)
        .maxAttempts(3)
        .questions(List.of())
        .build();
    quiz.setId(quizId);

    QuizAttempt activeAttempt = QuizAttempt.builder()
        .studentId(studentId)
        .studentName("Student One")
        .attemptNumber(1)
        .startedAt(LocalDateTime.now().minusMinutes(5))
        .build();
    activeAttempt.setId("attempt-1");
    activeAttempt.setQuiz(quiz);

    QuizAttemptStatusResponse mappedResponse = QuizAttemptStatusResponse.builder()
        .attemptId("attempt-1")
        .attemptStatus("IN_PROGRESS")
        .build();

    when(quizRepository.findByIdAndNotDeleted(quizId)).thenReturn(Optional.of(quiz));
    when(quizAttemptRepository.findInProgressAttempt(quizId, studentId)).thenReturn(Optional.of(activeAttempt));
    when(quizAttemptMapper.toAttemptStatusResponse(activeAttempt)).thenReturn(mappedResponse);

    QuizAttemptStatusResponse result = quizAttemptService.startAttemptWithQuestions(quizId, studentId, "Student One");

    assertThat(result.getAttemptId()).isEqualTo("attempt-1");
    assertThat(result.getAttemptStatus()).isEqualTo("IN_PROGRESS");
    verify(quizAttemptRepository, never()).save(any(QuizAttempt.class));
  }

  @Test
  void newAttemptStoresAssetAndContentSnapshotAtStart() {
    Quiz quiz = Quiz.builder().title("Snapshot quiz").description("At start")
        .roadmapId("roadmap-1").visible(true).durationMinutes(20).maxAttempts(2)
        .questions(List.of()).build();
    quiz.setId("quiz-snapshot");
    when(quizRepository.findByIdAndNotDeleted("quiz-snapshot")).thenReturn(Optional.of(quiz));
    when(quizAttemptRepository.findInProgressAttempt("quiz-snapshot", "student-1")).thenReturn(Optional.empty());
    when(quizAttemptRepository.countByQuizIdAndStudentId("quiz-snapshot", "student-1")).thenReturn(0);
    when(quizAttemptMapper.toJson(quiz)).thenReturn("{\"title\":\"Snapshot quiz\"}");
    when(mongoTemplate.findById("roadmap-1", RoadmapPublishedCurrent.class)).thenReturn(
        RoadmapPublishedCurrent.builder().roadmapId("roadmap-1").attachments(List.of(
            RoadmapActivityAttachment.builder().logicalActivityId("quiz-activity-1")
                .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-snapshot")
                .scope(RoadmapActivityAttachment.Scope.ROADMAP).build())).build());
    when(quizAttemptRepository.save(any(QuizAttempt.class))).thenAnswer(invocation -> {
      QuizAttempt saved = invocation.getArgument(0); saved.setId("attempt-new"); return saved;
    });
    when(quizAttemptMapper.toAttemptStatusResponse(any(QuizAttempt.class)))
        .thenReturn(QuizAttemptStatusResponse.builder().attemptId("attempt-new").build());

    quizAttemptService.startAttemptWithQuestions("quiz-snapshot", "student-1", "Student");

    org.mockito.ArgumentCaptor<QuizAttempt> captor = org.mockito.ArgumentCaptor.forClass(QuizAttempt.class);
    verify(quizAttemptRepository).save(captor.capture());
    assertThat(captor.getValue().getRoadmapId()).isEqualTo("roadmap-1");
    assertThat(captor.getValue().getAssetId()).isEqualTo("quiz-snapshot");
    assertThat(captor.getValue().getContentSnapshotJson()).contains("Snapshot quiz");
    assertThat(captor.getValue().getLogicalActivityId()).isEqualTo("quiz-activity-1");
  }

  @Test
  void allocationPlacementIdentityIsCopiedIntoAttemptSnapshot() {
    Quiz quiz = Quiz.builder().title("Class quiz").roadmapId("roadmap-1").visible(true)
        .durationMinutes(20).maxAttempts(3).questions(List.of()).build();
    quiz.setId("quiz-class");
    ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
    allocation.setId("allocation-1"); allocation.setRoadmapId("roadmap-1"); allocation.setRoadmapVersionId("legacy-v2");
    ClassActivityPlacement placement = ClassActivityPlacement.builder().id("placement-1")
        .logicalActivityId("activity-class-1").allocationId("allocation-1").assetId("quiz-class")
        .assetType(RoadmapActivityAttachment.AssetType.QUIZ).active(true).build();
    when(quizRepository.findByIdAndNotDeleted("quiz-class")).thenReturn(Optional.of(quiz));
    when(allocations.requireLearnerAllocationForRoadmap("allocation-1", "roadmap-1", "student-1")).thenReturn(allocation);
    when(mongoTemplate.findOne(any(Query.class), org.mockito.ArgumentMatchers.eq(QuizAttempt.class))).thenReturn(null);
    when(mongoTemplate.findOne(any(Query.class), org.mockito.ArgumentMatchers.eq(ClassActivityPlacement.class))).thenReturn(placement);
    when(mongoTemplate.count(any(Query.class), org.mockito.ArgumentMatchers.eq(QuizAttempt.class))).thenReturn(0L);
    when(quizAttemptMapper.toJson(quiz)).thenReturn("{\"title\":\"Class quiz\"}");
    when(quizAttemptRepository.save(any(QuizAttempt.class))).thenAnswer(invocation -> invocation.getArgument(0));
    when(quizAttemptMapper.toAttemptStatusResponse(any(QuizAttempt.class)))
        .thenReturn(QuizAttemptStatusResponse.builder().attemptId("attempt-class").build());

    quizAttemptService.startAttemptWithQuestions("quiz-class", "student-1", "Student", "allocation-1");

    org.mockito.ArgumentCaptor<QuizAttempt> captor = org.mockito.ArgumentCaptor.forClass(QuizAttempt.class);
    verify(quizAttemptRepository).save(captor.capture());
    assertThat(captor.getValue().getLogicalActivityId()).isEqualTo("activity-class-1");
    assertThat(captor.getValue().getPlacementId()).isEqualTo("placement-1");
    assertThat(captor.getValue().getAllocationId()).isEqualTo("allocation-1");
    assertThat(captor.getValue().getRoadmapVersionId()).isEqualTo("legacy-v2");
  }

  @Test
  void explicitRedoRequirementAllowsNewAttemptAfterNormalLimit() {
    Quiz quiz = Quiz.builder().title("Changed quiz").roadmapId("roadmap-1").visible(true)
        .durationMinutes(20).maxAttempts(1).questions(List.of()).build();
    quiz.setId("quiz-redo");
    ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
    allocation.setId("allocation-1"); allocation.setRoadmapId("roadmap-1"); allocation.setRoadmapVersionId("current-v2");
    ClassActivityPlacement placement = ClassActivityPlacement.builder().id("placement-1")
        .logicalActivityId("activity-1").allocationId("allocation-1").assetId("quiz-redo")
        .assetType(RoadmapActivityAttachment.AssetType.QUIZ).active(true).build();
    LearningRedoRequirement requirement = LearningRedoRequirement.builder().id("redo-1").build();
    when(quizRepository.findByIdAndNotDeleted("quiz-redo")).thenReturn(Optional.of(quiz));
    when(allocations.requireLearnerAllocationForRoadmap("allocation-1", "roadmap-1", "student-1")).thenReturn(allocation);
    when(mongoTemplate.findOne(any(Query.class), eq(QuizAttempt.class))).thenReturn(null);
    when(mongoTemplate.findOne(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(placement);
    when(mongoTemplate.count(any(Query.class), eq(QuizAttempt.class))).thenReturn(1L);
    when(redoRequirements.pending("allocation-1", "activity-1", "quiz-redo", "student-1")).thenReturn(requirement);
    when(quizAttemptMapper.toJson(quiz)).thenReturn("{\"title\":\"Changed quiz\"}");
    when(quizAttemptRepository.save(any(QuizAttempt.class))).thenAnswer(invocation -> invocation.getArgument(0));
    when(quizAttemptMapper.toAttemptStatusResponse(any(QuizAttempt.class)))
        .thenReturn(QuizAttemptStatusResponse.builder().attemptId("attempt-redo").build());

    quizAttemptService.startAttemptWithQuestions("quiz-redo", "student-1", "Student", "allocation-1");

    org.mockito.ArgumentCaptor<QuizAttempt> captor = org.mockito.ArgumentCaptor.forClass(QuizAttempt.class);
    verify(quizAttemptRepository).save(captor.capture());
    assertThat(captor.getValue().getAttemptNumber()).isEqualTo(2);
    assertThat(captor.getValue().getRedoRequirementId()).isEqualTo("redo-1");
  }

  @Test
  void classAttemptCountIsScopedToTheValidatedAllocation() {
    Quiz quiz = Quiz.builder().roadmapId("roadmap-1").build();
    quiz.setId("quiz-1");
    ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
    allocation.setId("allocation-1");
    allocation.setRoadmapId("roadmap-1");
    allocation.setRoadmapVersionId("version-4");
    when(quizRepository.findByIdAndNotDeleted("quiz-1")).thenReturn(Optional.of(quiz));
    when(allocations.requireLearnerAllocationForRoadmap("allocation-1", "roadmap-1", "student-1"))
        .thenReturn(allocation);
    when(mongoTemplate.count(any(Query.class), eq(QuizAttempt.class))).thenReturn(2L);

    assertThat(quizAttemptService.getAttemptCount("quiz-1", "student-1", "allocation-1")).isEqualTo(2);
    verify(mongoTemplate).count(argThat(query -> query.getQueryObject().getString("allocation_id").equals("allocation-1")
            && query.getQueryObject().getString("roadmap_version_id").equals("version-4")),
        eq(QuizAttempt.class));
  }

  @Test
  void canResumeOwnedInProgressAttemptFromHistoricalAllocationVersion() {
    Quiz quiz = Quiz.builder().roadmapId("roadmap-1").durationMinutes(30).build();
    quiz.setId("quiz-1");
    QuizAttempt attempt = QuizAttempt.builder().studentId("student-1").allocationId("allocation-1")
        .roadmapVersionId("version-1").startedAt(LocalDateTime.now().minusMinutes(2)).build();
    attempt.setId("attempt-1");
    attempt.setQuiz(quiz);
    GetQuizAttemptActiveResponse resume = GetQuizAttemptActiveResponse.builder().build();
    when(quizAttemptRepository.findByIdAndNotDeleted("attempt-1")).thenReturn(Optional.of(attempt));
    when(quizAttemptMapper.toActiveResponseResume(attempt)).thenReturn(resume);

    assertThat(quizAttemptService.getActiveAttemptById("attempt-1", "student-1")).isSameAs(resume);
    verify(allocations).requireHistoricalLearnerVersion("allocation-1", "roadmap-1", "version-1", "student-1");
  }

  @Test
  void cannotResumeAnotherLearnersHistoricalAttempt() {
    Quiz quiz = Quiz.builder().roadmapId("roadmap-1").durationMinutes(30).build();
    QuizAttempt attempt = QuizAttempt.builder().studentId("student-1").allocationId("allocation-1")
        .roadmapVersionId("version-1").startedAt(LocalDateTime.now().minusMinutes(2)).build();
    attempt.setId("attempt-1");
    attempt.setQuiz(quiz);
    when(quizAttemptRepository.findByIdAndNotDeleted("attempt-1")).thenReturn(Optional.of(attempt));

    assertThatThrownBy(() -> quizAttemptService.getActiveAttemptById("attempt-1", "student-2"))
        .isInstanceOf(com.techmap.learning.exception.AppException.class);
    verify(allocations, never()).requireHistoricalLearnerVersion(any(), any(), any(), any());
    verify(quizAttemptMapper, never()).toActiveResponseResume(any());
  }

  @Test
  void submittedHistoricalAttemptCannotBeResumed() {
    Quiz quiz = Quiz.builder().roadmapId("roadmap-1").durationMinutes(30).build();
    QuizAttempt attempt = QuizAttempt.builder().studentId("student-1").allocationId("allocation-1")
        .roadmapVersionId("version-1").startedAt(LocalDateTime.now().minusMinutes(2))
        .submittedAt(LocalDateTime.now().minusMinutes(1)).build();
    attempt.setId("attempt-submitted");
    attempt.setQuiz(quiz);
    GetQuizAttemptActiveResponse newAttempt = GetQuizAttemptActiveResponse.builder().build();
    when(quizAttemptRepository.findByIdAndNotDeleted("attempt-submitted")).thenReturn(Optional.of(attempt));
    when(quizAttemptMapper.toActiveResponseNew()).thenReturn(newAttempt);

    assertThat(quizAttemptService.getActiveAttemptById("attempt-submitted", "student-1")).isSameAs(newAttempt);
    verify(quizAttemptMapper, never()).toActiveResponseResume(any());
  }

  @Test
  void cannotResumeHistoricalAttemptWhenLearnerNoLongerHasAllocationHistoryAccess() {
    Quiz quiz = Quiz.builder().roadmapId("roadmap-1").durationMinutes(30).build();
    QuizAttempt attempt = QuizAttempt.builder().studentId("student-1").allocationId("allocation-1")
        .roadmapVersionId("version-1").startedAt(LocalDateTime.now().minusMinutes(2)).build();
    attempt.setId("attempt-1");
    attempt.setQuiz(quiz);
    when(quizAttemptRepository.findByIdAndNotDeleted("attempt-1")).thenReturn(Optional.of(attempt));
    when(allocations.requireHistoricalLearnerVersion("allocation-1", "roadmap-1", "version-1", "student-1"))
        .thenThrow(new com.techmap.shared.exception.AppException(
            com.techmap.shared.exception.ErrorCode.CANNOT_ACCESS_RESOURCE));

    assertThatThrownBy(() -> quizAttemptService.getActiveAttemptById("attempt-1", "student-1"))
        .isInstanceOf(com.techmap.shared.exception.AppException.class);
    verify(quizAttemptMapper, never()).toActiveResponseResume(any());
  }
}
