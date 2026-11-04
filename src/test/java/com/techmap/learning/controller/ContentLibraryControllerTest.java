package com.techmap.learning.controller;

import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.dto.request.SaveContentCopyRequest;
import com.techmap.learning.dto.request.CreateQuestionRequest;
import com.techmap.learning.dto.response.assignment.AssignmentResponse;
import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.learning.service.QuizService;
import com.techmap.learning.service.QuestionService;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.service.AssetDuplicateRequestService;
import com.techmap.learning.repository.QuestionRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.repository.FlashcardSetRepository;
import com.techmap.learning.repository.impl.AssignmentRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.shared.utils.AuthenticationUtil;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.junit.jupiter.api.AfterEach;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import org.mockito.ArgumentCaptor;

class ContentLibraryControllerTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final QuizService quizzes = mock(QuizService.class);
    private final QuestionService questions = mock(QuestionService.class);
    private final IAssignmentService assignments = mock(IAssignmentService.class);
    private final FlashcardService flashcards = mock(FlashcardService.class);
    private final QuizRepository quizRepository = mock(QuizRepository.class);
    private final AssignmentRepository assignmentRepository = mock(AssignmentRepository.class);
    private final FlashcardSetRepository flashcardSetRepository = mock(FlashcardSetRepository.class);
    private final QuestionRepository questionRepository = mock(QuestionRepository.class);
    private final AssetDuplicateRequestService duplicateRequests = mock(AssetDuplicateRequestService.class);
    private final ContentLibraryController controller = new ContentLibraryController(mongo, quizzes, questions, assignments, flashcards,
            quizRepository, assignmentRepository, flashcardSetRepository, questionRepository, duplicateRequests, new ObjectMapper());

    @AfterEach void clearAuthentication() { SecurityContextHolder.clearContext(); }

    @Test
    void returnsOnlyPagedAssetSummariesForAuthenticatedOwner() {
        {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
            when(mongo.count(any(Query.class), eq(Quiz.class))).thenReturn(2L);
            Quiz quiz = Quiz.builder().teacherId("teacher-1").title("Algebra").description("Basics")
                    .questions(List.of(com.techmap.learning.entity.Question.builder().questionText("secret").build())).build();
            quiz.setId("quiz-1");
            when(mongo.find(any(Query.class), eq(Quiz.class))).thenReturn(List.of(quiz));

            var response = controller.list(RoadmapActivityAttachment.AssetType.QUIZ, "alg", 1, 1).getResult();

            assertThat(response.data()).singleElement().satisfies(asset -> {
                assertThat(asset.id()).isEqualTo("quiz-1");
                assertThat(asset.title()).isEqualTo("Algebra");
                assertThat(asset.listed()).isNull(); // Legacy records without the catalog field remain discoverable.
            });
            assertThat(response.page()).isEqualTo(1);
            assertThat(response.totalElements()).isEqualTo(2L);
            assertThat(response.totalPages()).isEqualTo(2);
        }
    }

    @Test
    void rejectsPageSizesAboveTheBoundedLimit() {
        assertThatThrownBy(() -> controller.list(RoadmapActivityAttachment.AssetType.QUIZ, "", 0, 101))
                .isInstanceOf(RuntimeException.class);
        verifyNoInteractions(mongo);
    }

    @Test
    void serverPaginationCanFetchTheHundredAndFirstAssetAndAlwaysScopesToOwnerAndCatalog() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
        when(mongo.count(any(Query.class), eq(Quiz.class))).thenReturn(101L);
        Quiz quiz = Quiz.builder().teacherId("teacher-1").title("Asset 101").build(); quiz.setId("quiz-101");
        when(mongo.find(any(Query.class), eq(Quiz.class))).thenReturn(List.of(quiz));

        var result = controller.list(RoadmapActivityAttachment.AssetType.QUIZ, "asset", 2, 50).getResult();

        ArgumentCaptor<Query> captured = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(captured.capture(), eq(Quiz.class));
        assertThat(captured.getValue().getSkip()).isEqualTo(100L);
        assertThat(captured.getValue().getLimit()).isEqualTo(50);
        String criteria = captured.getValue().getQueryObject().toJson();
        assertThat(criteria).contains("teacher_id", "teacher-1", "library_listed", "$regularExpression", "asset");
        assertThat(result.data()).singleElement().satisfies(asset -> assertThat(asset.id()).isEqualTo("quiz-101"));
        assertThat(result.totalElements()).isEqualTo(101L);
    }

    @Test
    void onlyTheOwningTeacherCanChangeCatalogVisibility() {
        {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("other-teacher", null, List.of()));
            Quiz quiz = Quiz.builder().teacherId("owner").title("Quiz").build();
            quiz.setId("quiz-1");
            when(mongo.findById("quiz-1", Quiz.class)).thenReturn(quiz);

            assertThatThrownBy(() -> controller.setListed(RoadmapActivityAttachment.AssetType.QUIZ,
                    "quiz-1", new ContentLibraryController.ListedRequest(true)))
                    .isInstanceOf(RuntimeException.class);
            verify(mongo, never()).save(any());
        }
    }

    @Test
    void changingLibraryListingPreservesVisibilityAndOnlySavesTheOwnedAsset() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
        Quiz quiz = Quiz.builder().teacherId("teacher-1").title("Used quiz").visible(true).libraryListed(true).build();
        quiz.setId("quiz-1");
        when(mongo.findById("quiz-1", Quiz.class)).thenReturn(quiz);
        when(mongo.save(quiz)).thenReturn(quiz);

        var result = controller.setListed(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-1",
                new ContentLibraryController.ListedRequest(false)).getResult();

        assertThat(result.listed()).isFalse();
        assertThat(quiz.getVisible()).isTrue();
        verify(mongo).findById("quiz-1", Quiz.class);
        verify(mongo).save(quiz);
    }

    @Test
    void directLibraryCreationListsAssetsWithoutAttachingThemToARoadmap() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
        when(assignments.createLibraryAssignment(any())).thenReturn(
                AssignmentResponse.builder().id("assignment-1").title("Assignment").description("desc").build());
        when(flashcards.createLibrarySet("Cards", "desc", "teacher-1")).thenReturn(
                FlashcardDtos.SetResponse.builder().id("set-1").title("Cards").description("desc").build());

        assertThatThrownBy(() -> controller.create(new ContentLibraryController.CreateLibraryAssetRequest(
                RoadmapActivityAttachment.AssetType.QUIZ, "Quiz", "desc", null, 45, 3)))
                .isInstanceOf(RuntimeException.class);
        var assignment = controller.create(new ContentLibraryController.CreateLibraryAssetRequest(
                RoadmapActivityAttachment.AssetType.ASSIGNMENT, "Assignment", "desc", EAssignmentType.FILE_UPLOAD, null, null)).getResult();
        var flashcard = controller.create(new ContentLibraryController.CreateLibraryAssetRequest(
                RoadmapActivityAttachment.AssetType.FLASHCARD, "Cards", "desc", null, null, null)).getResult();

        assertThat(assignment.id()).isEqualTo("assignment-1");
        assertThat(flashcard.id()).isEqualTo("set-1");
        assertThat(assignment.listed()).isTrue();
        assertThat(flashcard.listed()).isTrue();
        verifyNoInteractions(quizzes);
        verify(assignments).createLibraryAssignment(argThat(request -> request.type() == EAssignmentType.FILE_UPLOAD));
        verifyNoInteractions(mongo);
    }

    @Test
    void previewReturnsLibraryListingStateOnlyForTheAssetOwner() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
        Quiz quiz = Quiz.builder().teacherId("teacher-1").title("Draft quiz").libraryListed(false).build();
        quiz.setId("quiz-1");
        when(mongo.findById("quiz-1", Quiz.class)).thenReturn(quiz);
        when(questionRepository.findByQuizIdAndDeletedFalse("quiz-1")).thenReturn(List.of());

        var result = controller.preview(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-1").getResult();

        assertThat(result.listed()).isFalse();
        assertThat(result.id()).isEqualTo("quiz-1");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("other-teacher", null, List.of()));
        assertThatThrownBy(() -> controller.preview(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-1"))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void saveCopyCreatesAnUnplacedListedQuizOnlyAfterTheTeacherOwnsItsSource() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
        Quiz source = Quiz.builder().teacherId("teacher-1").title("Source").build();
        source.setId("quiz-source");
        when(quizRepository.findByIdAndNotDeleted("quiz-source")).thenReturn(java.util.Optional.of(source));
        when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> {
            Quiz saved = invocation.getArgument(0);
            if (saved.getId() == null) saved.setId("quiz-copy");
            return saved;
        });
        when(questionRepository.saveAll(any(Iterable.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(duplicateRequests.reserve(eq("QUIZ"), eq("quiz-source"), eq("teacher-1"), eq("Copied quiz"),
                eq("request-1"), any())).thenReturn(new AssetDuplicateRequestService.Reservation("reservation-1", null));

        var request = new SaveContentCopyRequest(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-source", "request-1",
                "Copied quiz", "Updated description", null, 15, 2, List.of(), null);

        var result = controller.saveCopy(request).getResult();

        assertThat(result.id()).isEqualTo("quiz-copy");
        assertThat(result.listed()).isTrue();
        ArgumentCaptor<Quiz> savedQuiz = ArgumentCaptor.forClass(Quiz.class);
        verify(quizRepository, times(2)).save(savedQuiz.capture());
        Quiz copy = savedQuiz.getAllValues().get(0);
        assertThat(copy.getTeacherId()).isEqualTo("teacher-1");
        assertThat(copy.getRoadmapId()).isNull();
        assertThat(copy.getNodeId()).isNull();
        assertThat(copy.getVisible()).isFalse();
        assertThat(copy.getLibraryListed()).isTrue();
        verify(duplicateRequests).complete(any(), eq("quiz-copy"));
    }

    @Test
    void saveCopyCreatesAnAssignmentWithoutCopyingItsFileOrPlacement() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
        Assignment source = Assignment.builder().teacherId("teacher-1").title("Source assignment").build();
        source.setId("assignment-source");
        when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-source")).thenReturn(java.util.Optional.of(source));
        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(invocation -> {
            Assignment saved = invocation.getArgument(0); saved.setId("assignment-copy"); return saved;
        });
        when(duplicateRequests.reserve(eq("ASSIGNMENT"), eq("assignment-source"), eq("teacher-1"), eq("Assignment copy"),
                eq("request-assignment"), any())).thenReturn(new AssetDuplicateRequestService.Reservation("reservation-assignment", null));

        var request = new SaveContentCopyRequest(RoadmapActivityAttachment.AssetType.ASSIGNMENT, "assignment-source",
                "request-assignment", "Assignment copy", "Instructions", EAssignmentType.FILE_UPLOAD, null, null, null, null);
        var result = controller.saveCopy(request).getResult();

        assertThat(result.id()).isEqualTo("assignment-copy");
        ArgumentCaptor<Assignment> saved = ArgumentCaptor.forClass(Assignment.class);
        verify(assignmentRepository).save(saved.capture());
        assertThat(saved.getValue().getRoadmapId()).isNull();
        assertThat(saved.getValue().getAllocationId()).isNull();
        assertThat(saved.getValue().getFileUrl()).isNull();
        assertThat(saved.getValue().getLibraryListed()).isTrue();
        verify(duplicateRequests).complete(any(), eq("assignment-copy"));
    }

    @Test
    void saveCopyCreatesFlashcardsFromTheEditedCardPayload() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
        FlashcardSet source = FlashcardSet.builder().teacherId("teacher-1").title("Source set").build();
        source.setId("set-source");
        when(flashcardSetRepository.findByIdAndDeletedFalse("set-source")).thenReturn(java.util.Optional.of(source));
        when(flashcardSetRepository.save(any(FlashcardSet.class))).thenAnswer(invocation -> {
            FlashcardSet saved = invocation.getArgument(0); saved.setId("set-copy"); return saved;
        });
        when(duplicateRequests.reserve(eq("FLASHCARD"), eq("set-source"), eq("teacher-1"), eq("Set copy"),
                eq("request-flashcard"), any())).thenReturn(new AssetDuplicateRequestService.Reservation("reservation-flashcard", null));

        var request = new SaveContentCopyRequest(RoadmapActivityAttachment.AssetType.FLASHCARD, "set-source",
                "request-flashcard", "Set copy", "Updated", null, null, null, null,
                List.of(new SaveContentCopyRequest.FlashcardCopy("Front", "Back", "Hint")));
        var result = controller.saveCopy(request).getResult();

        assertThat(result.id()).isEqualTo("set-copy");
        ArgumentCaptor<FlashcardSet> saved = ArgumentCaptor.forClass(FlashcardSet.class);
        verify(flashcardSetRepository).save(saved.capture());
        assertThat(saved.getValue().getRoadmapId()).isNull();
        assertThat(saved.getValue().getCards()).singleElement().satisfies(card -> {
            assertThat(card.getFrontContent()).isEqualTo("Front");
            assertThat(card.getBackContent()).isEqualTo("Back");
            assertThat(card.getHint()).isEqualTo("Hint");
        });
        assertThat(saved.getValue().getLibraryListed()).isTrue();
        verify(duplicateRequests).complete(any(), eq("set-copy"));
    }

    @Test
    void saveCopyRejectsASourceOwnedByAnotherTeacherBeforeReservingAnIdempotencyRequest() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-2", null, List.of()));
        Quiz source = Quiz.builder().teacherId("teacher-1").title("Private source").build();
        source.setId("quiz-source");
        when(quizRepository.findByIdAndNotDeleted("quiz-source")).thenReturn(java.util.Optional.of(source));

        var request = new SaveContentCopyRequest(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-source", "request-2",
                "Copy", null, null, 15, 2, List.of(), null);

        assertThatThrownBy(() -> controller.saveCopy(request)).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(duplicateRequests);
        verify(quizRepository, never()).save(any());
    }

    @Test
    void saveCopyRejectsMissingTypeSpecificPayloadBeforeReadingOrCreatingAssets() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
        var request = new SaveContentCopyRequest(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-source", "request-3",
                "Copy", null, null, 15, 2, null, null);

        assertThatThrownBy(() -> controller.saveCopy(request)).isInstanceOf(RuntimeException.class);

        verifyNoInteractions(quizRepository, duplicateRequests, mongo);
    }

    @Test
    void previewReturnsOwnedAssetContentWithoutCallingMutationServices() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
        Quiz quiz = Quiz.builder().teacherId("teacher-1").title("Preview quiz").description("Read only").build();
        quiz.setId("quiz-preview");
        when(mongo.findById("quiz-preview", Quiz.class)).thenReturn(quiz);
        when(questionRepository.findByQuizIdAndDeletedFalse("quiz-preview")).thenReturn(List.of());

        var result = controller.preview(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-preview").getResult();

        assertThat(result.id()).isEqualTo("quiz-preview");
        assertThat(result.assetType()).isEqualTo("QUIZ");
        assertThat(result.title()).isEqualTo("Preview quiz");
        assertThat(result.questions()).isEmpty();
        verify(mongo, never()).save(any());
        verifyNoInteractions(quizzes, assignments, flashcards);
    }

    @Test
    void previewDoesNotReturnAnAssetOwnedByAnotherTeacher() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-2", null, List.of()));
        Quiz quiz = Quiz.builder().teacherId("teacher-1").title("Private quiz").build();
        quiz.setId("quiz-private");
        when(mongo.findById("quiz-private", Quiz.class)).thenReturn(quiz);

        assertThatThrownBy(() -> controller.preview(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-private"))
                .isInstanceOf(RuntimeException.class);
        verify(questionRepository, never()).findByQuizIdAndDeletedFalse(any());
    }

    @Test
    void createsLibraryQuizAndFirstQuestionTogetherWithAnIdempotencyRecord() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
        QuizDetailResponse created = QuizDetailResponse.builder().id("quiz-new").title("First quiz").build();
        Quiz saved = Quiz.builder().teacherId("teacher-1").title("First quiz").libraryListed(true).build();
        saved.setId("quiz-new");
        when(duplicateRequests.reserve(eq("QUIZ_CREATE"), eq("NEW"), eq("teacher-1"), eq("First quiz"), eq("request-new"), anyString()))
                .thenReturn(new AssetDuplicateRequestService.Reservation("reservation-1", null));
        when(quizzes.createLibraryQuiz("First quiz", null, null, null, "teacher-1")).thenReturn(created);
        when(mongo.findById("quiz-new", Quiz.class)).thenReturn(saved);
        var question = new CreateQuestionRequest("A valid question?", com.techmap.learning.enums.QuestionType.SHORT_ANSWER,
                1, null, null, null, "Valid answer", List.of());

        var result = controller.createQuizWithQuestions(new ContentLibraryController.CreateLibraryQuizWithQuestionsRequest(
                "request-new", "First quiz", null, null, null, List.of(question))).getResult();

        assertThat(result.id()).isEqualTo("quiz-new");
        assertThat(result.listed()).isTrue();
        verify(questions).batchCreateQuestions(eq("quiz-new"), any(), eq("teacher-1"));
        verify(duplicateRequests).complete(any(), eq("quiz-new"));
    }

    @Test
    void doesNotCompleteLibraryQuizReservationWhenQuestionBatchFails() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
        when(duplicateRequests.reserve(eq("QUIZ_CREATE"), eq("NEW"), eq("teacher-1"), eq("First quiz"), eq("request-invalid"), anyString()))
                .thenReturn(new AssetDuplicateRequestService.Reservation("reservation-invalid", null));
        when(quizzes.createLibraryQuiz("First quiz", null, null, null, "teacher-1"))
                .thenReturn(QuizDetailResponse.builder().id("quiz-invalid").title("First quiz").build());
        var invalid = new CreateQuestionRequest("", com.techmap.learning.enums.QuestionType.SHORT_ANSWER,
                1, null, null, null, "", List.of());
        doThrow(new RuntimeException("invalid question batch")).when(questions)
                .batchCreateQuestions(eq("quiz-invalid"), any(), eq("teacher-1"));

        assertThatThrownBy(() -> controller.createQuizWithQuestions(new ContentLibraryController.CreateLibraryQuizWithQuestionsRequest(
                "request-invalid", "First quiz", null, null, null, List.of(invalid)))).isInstanceOf(RuntimeException.class);

        verify(duplicateRequests, never()).complete(any(), anyString());
    }

    @Test
    void replaysACompletedLibraryQuizCreationWithoutCreatingItAgain() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher-1", null, List.of()));
        when(duplicateRequests.reserve(eq("QUIZ_CREATE"), eq("NEW"), eq("teacher-1"), eq("First quiz"), eq("request-replay"), anyString()))
                .thenReturn(new AssetDuplicateRequestService.Reservation("reservation-replay", "quiz-replayed"));
        Quiz saved = Quiz.builder().teacherId("teacher-1").title("First quiz").libraryListed(true).build();
        saved.setId("quiz-replayed");
        when(mongo.findById("quiz-replayed", Quiz.class)).thenReturn(saved);
        var question = new CreateQuestionRequest("Question", com.techmap.learning.enums.QuestionType.SHORT_ANSWER,
                1, null, null, null, "Answer", List.of());

        var result = controller.createQuizWithQuestions(new ContentLibraryController.CreateLibraryQuizWithQuestionsRequest(
                "request-replay", "First quiz", null, null, null, List.of(question))).getResult();

        assertThat(result.id()).isEqualTo("quiz-replayed");
        verifyNoInteractions(quizzes, questions);
        verify(duplicateRequests, never()).complete(any(), anyString());
    }
}
