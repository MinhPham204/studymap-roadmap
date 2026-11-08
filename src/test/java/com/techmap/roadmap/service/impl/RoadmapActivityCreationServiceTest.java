package com.techmap.roadmap.service.impl;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.CreateQuestionRequest;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.dto.response.assignment.AssignmentResponse;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.QuizService;
import com.techmap.learning.service.QuestionService;
import com.techmap.roadmap.dto.request.roadmap.CreateAndAttachRoadmapActivityRequest;
import com.techmap.roadmap.dto.request.roadmap.AttachRoadmapActivityRequest;
import com.techmap.roadmap.dto.response.roadmap.RoadmapDraftResponse;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapDraftActivityCreation;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.junit.jupiter.api.Test;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RoadmapActivityCreationServiceTest {
    private final QuizService quizzes = mock(QuizService.class);
    private final QuestionService questions = mock(QuestionService.class);
    private final IAssignmentService assignments = mock(IAssignmentService.class);
    private final FlashcardService flashcards = mock(FlashcardService.class);
    private final RoadmapDraftService drafts = mock(RoadmapDraftService.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final RoadmapActivityCreationService service = new RoadmapActivityCreationService(quizzes, questions, assignments,
            flashcards, drafts, mongo, new ObjectMapper());

    private void setupIdempotency() {
        when(mongo.findById(anyString(), eq(RoadmapDraftActivityCreation.class))).thenReturn(null);
        when(mongo.insert(any(RoadmapDraftActivityCreation.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void createsAssignmentWithoutClassAllocationAndAttachesItToSelectedDraftRoadmap() {
        setupIdempotency();
        when(assignments.createAssignment(eq("roadmap-1"), any())).thenReturn(AssignmentResponse.builder()
                .id("assignment-1").title("Practice").build());
        when(drafts.attachActivity(eq("roadmap-1"), any(), eq("teacher-1"))).thenReturn(mock(RoadmapDraftResponse.class));
        var request = new CreateAndAttachRoadmapActivityRequest("request-assignment", RoadmapActivityAttachment.AssetType.ASSIGNMENT,
                RoadmapActivityAttachment.Scope.ROADMAP, null, 2, null,
                new CreateAssignmentRequest("Practice", "Description", EAssignmentType.TEXT_SUBMISSION, false,
                        new Date(1000), new Date(2000), null), null, null);

        var result = service.createAndAttach("roadmap-1", request, "teacher-1");

        assertThat(result.assetId()).isEqualTo("assignment-1");
        var attached = org.mockito.ArgumentCaptor.forClass(AttachRoadmapActivityRequest.class);
        verify(drafts).attachActivity(eq("roadmap-1"), attached.capture(), eq("teacher-1"));
        assertThat(attached.getValue().scope()).isEqualTo(RoadmapActivityAttachment.Scope.ROADMAP);
        assertThat(attached.getValue().nodeId()).isNull();
        assertThat(attached.getValue().assetId()).isEqualTo("assignment-1");
        verify(assignments).createAssignment(eq("roadmap-1"), argThat(value -> value.allocationId() == null
                && !value.visible() && value.startDate() == null && value.endDate() == null));
    }

    @Test
    void createsFlashcardSetAsHiddenLibraryAssetBeforeDraftAttachment() {
        setupIdempotency();
        when(flashcards.createSetWithInitialCards(any(), any(), eq("teacher-1"))).thenAnswer(invocation -> {
            FlashcardDtos.CreateSetRequest created = invocation.getArgument(0);
            assertThat(created.getRoadmapId()).isEqualTo("roadmap-1");
            assertThat(created.getNodeId()).isNull();
            assertThat(created.getVisible()).isFalse();
            return FlashcardDtos.SetResponse.builder().id("flashcard-1").title("Vocabulary").build();
        });
        when(drafts.attachActivity(eq("roadmap-1"), any(), eq("teacher-1"))).thenReturn(mock(RoadmapDraftResponse.class));
        FlashcardDtos.CreateSetRequest content = FlashcardDtos.CreateSetRequest.builder().title("Vocabulary")
                .description("Unit terms").visible(true).build();
        var request = new CreateAndAttachRoadmapActivityRequest("request-flashcard", RoadmapActivityAttachment.AssetType.FLASHCARD,
                RoadmapActivityAttachment.Scope.ROADMAP, null, 0, null, null, content, null,
                java.util.List.of(FlashcardDtos.CardRequest.builder().frontContent("Term").backContent("Definition").build()));

        var result = service.createAndAttach("roadmap-1", request, "teacher-1");

        assertThat(result.assetId()).isEqualTo("flashcard-1");
        verify(drafts).attachActivity(eq("roadmap-1"), argThat(value ->
                value.assetType() == RoadmapActivityAttachment.AssetType.FLASHCARD && value.assetId().equals("flashcard-1")),
                eq("teacher-1"));
        verify(flashcards).createSetWithInitialCards(eq(content), anyList(), eq("teacher-1"));
    }

    @Test
    void replaysCreateRequestWithoutCreatingOrAttachingASecondAsset() {
        final RoadmapDraftActivityCreation[] persisted = { null };
        when(mongo.findById(anyString(), eq(RoadmapDraftActivityCreation.class))).thenAnswer(invocation -> persisted[0]);
        when(mongo.insert(any(RoadmapDraftActivityCreation.class))).thenAnswer(invocation -> {
            persisted[0] = invocation.getArgument(0);
            return persisted[0];
        });
        when(assignments.createAssignment(eq("roadmap-1"), any())).thenReturn(AssignmentResponse.builder()
                .id("assignment-once").title("Practice").build());
        when(drafts.attachActivity(eq("roadmap-1"), any(), eq("teacher-1"))).thenReturn(mock(RoadmapDraftResponse.class));
        when(drafts.getOrInitialize("roadmap-1")).thenReturn(mock(RoadmapDraftResponse.class));
        var request = new CreateAndAttachRoadmapActivityRequest("same-request", RoadmapActivityAttachment.AssetType.ASSIGNMENT,
                RoadmapActivityAttachment.Scope.ROADMAP, null, 0, null,
                new CreateAssignmentRequest("Practice", "Text", EAssignmentType.TEXT_SUBMISSION, false, null, null, null), null, null);

        var first = service.createAndAttach("roadmap-1", request, "teacher-1");
        var retry = service.createAndAttach("roadmap-1", request, "teacher-1");

        assertThat(first.assetId()).isEqualTo(retry.assetId());
        verify(assignments, times(1)).createAssignment(eq("roadmap-1"), any());
        verify(drafts, times(1)).attachActivity(eq("roadmap-1"), any(), eq("teacher-1"));
    }

    @Test
    void rejectsNodeScopedCreationForAssignment() {
        var request = new CreateAndAttachRoadmapActivityRequest("request-node-assignment", RoadmapActivityAttachment.AssetType.ASSIGNMENT,
                RoadmapActivityAttachment.Scope.NODE, "node-1", 0, null,
                new CreateAssignmentRequest("Practice", "Text", EAssignmentType.TEXT_SUBMISSION, false, null, null, null), null, null);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.createAndAttach("roadmap-1", request, "teacher-1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verifyNoInteractions(quizzes, assignments, flashcards, drafts, mongo);
    }

    @Test
    void rejectsAssignmentWithoutLearnerInstructionsBeforePersisting() {
        var request = new CreateAndAttachRoadmapActivityRequest("request-no-instructions", RoadmapActivityAttachment.AssetType.ASSIGNMENT,
                RoadmapActivityAttachment.Scope.ROADMAP, null, 0, null,
                new CreateAssignmentRequest("Practice", "   ", EAssignmentType.TEXT_SUBMISSION, false, null, null, null), null, null);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.createAndAttach("roadmap-1", request, "teacher-1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verifyNoInteractions(assignments, drafts, mongo);
    }

    @Test
    void rejectsFlashcardSetWithoutACompleteFirstCardBeforePersisting() {
        var request = new CreateAndAttachRoadmapActivityRequest("request-invalid-card", RoadmapActivityAttachment.AssetType.FLASHCARD,
                RoadmapActivityAttachment.Scope.ROADMAP, null, 0, null, null,
                FlashcardDtos.CreateSetRequest.builder().title("Vocabulary").build(), null,
                java.util.List.of(FlashcardDtos.CardRequest.builder().frontContent("Term").backContent(" ").build()));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.createAndAttach("roadmap-1", request, "teacher-1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verifyNoInteractions(flashcards, drafts, mongo);
    }

    @Test
    void rejectsRoadmapScopedCreationWithoutAssetPayload() {
        var request = new CreateAndAttachRoadmapActivityRequest("request-roadmap", RoadmapActivityAttachment.AssetType.QUIZ,
                RoadmapActivityAttachment.Scope.ROADMAP, null, 0, null, null, null, null);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.createAndAttach("roadmap-1", request, "teacher-1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verifyNoInteractions(quizzes, assignments, flashcards, drafts, mongo);
    }

    @Test
    void createsQuizWithInitialQuestionBeforeAttachingItToDraftNode() {
        setupIdempotency();
        when(quizzes.createQuiz(any(CreateQuizRequest.class), eq("teacher-1"))).thenReturn(
                QuizDetailResponse.builder().id("quiz-1").title("Quiz title").build());
        when(drafts.attachActivity(eq("roadmap-1"), any(), eq("teacher-1"))).thenReturn(mock(RoadmapDraftResponse.class));
        var firstQuestion = new CreateQuestionRequest("Question text", com.techmap.learning.enums.QuestionType.SHORT_ANSWER,
                1, null, null, null, "Answer", java.util.List.of());
        var request = new CreateAndAttachRoadmapActivityRequest("quiz-request", RoadmapActivityAttachment.AssetType.QUIZ,
                RoadmapActivityAttachment.Scope.NODE, "node-1", 0,
                new CreateQuizRequest("Quiz title", "Description", "roadmap-1", "node-1", false, null, null, 10, 1),
                null, null, java.util.List.of(firstQuestion));

        var result = service.createAndAttach("roadmap-1", request, "teacher-1");

        assertThat(result.assetId()).isEqualTo("quiz-1");
        org.mockito.InOrder order = inOrder(quizzes, questions, drafts);
        order.verify(quizzes).createQuiz(any(CreateQuizRequest.class), eq("teacher-1"));
        order.verify(questions).batchCreateQuestions(eq("quiz-1"), any(), eq("teacher-1"));
        order.verify(drafts).attachActivity(eq("roadmap-1"), any(), eq("teacher-1"));
    }

    @Test
    void rejectsQuizCreationWithoutAnyInitialQuestionBeforePersisting() {
        var request = new CreateAndAttachRoadmapActivityRequest("quiz-no-question", RoadmapActivityAttachment.AssetType.QUIZ,
                RoadmapActivityAttachment.Scope.NODE, "node-1", 0,
                new CreateQuizRequest("Quiz title", null, "roadmap-1", "node-1", false, null, null, null, null),
                null, null, java.util.List.of());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.createAndAttach("roadmap-1", request, "teacher-1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);

        verifyNoInteractions(quizzes, questions, assignments, flashcards, drafts);
    }

    @Test
    void doesNotAttachOrCompleteIdempotencyWhenInitialQuestionBatchFails() {
        setupIdempotency();
        when(quizzes.createQuiz(any(CreateQuizRequest.class), eq("teacher-1"))).thenReturn(
                QuizDetailResponse.builder().id("quiz-invalid-batch").title("Quiz title").build());
        var firstQuestion = new CreateQuestionRequest("Question text", com.techmap.learning.enums.QuestionType.SHORT_ANSWER,
                1, null, null, null, "Answer", java.util.List.of());
        var request = new CreateAndAttachRoadmapActivityRequest("quiz-invalid-batch-request", RoadmapActivityAttachment.AssetType.QUIZ,
                RoadmapActivityAttachment.Scope.NODE, "node-1", 0,
                new CreateQuizRequest("Quiz title", null, "roadmap-1", "node-1", false, null, null, null, null),
                null, null, java.util.List.of(firstQuestion));
        when(questions.batchCreateQuestions(eq("quiz-invalid-batch"), any(), eq("teacher-1")))
                .thenThrow(new com.techmap.shared.exception.AppException(com.techmap.shared.exception.ErrorCode.METHOD_ARGUMENT_NOT_VALID));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.createAndAttach("roadmap-1", request, "teacher-1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);

        verifyNoInteractions(drafts);
        verify(mongo, never()).insert(any(RoadmapDraftActivityCreation.class));
    }
}
