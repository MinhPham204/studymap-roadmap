package com.techmap.learning.knowledgecheck;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.techmap.learning.entity.*;
import com.techmap.learning.enums.QuestionType;
import com.techmap.learning.repository.*;
import com.techmap.learning.mapper.QuizAttemptMapper;
import com.techmap.learning.service.impl.QuizAttemptServiceImpl;
import com.techmap.learning.service.impl.QuestionServiceImpl;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.service.LearningRedoRequirementService;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import com.techmap.learning.service.AssetDuplicateRequestService;
import com.techmap.learning.dto.request.*;
import com.techmap.learning.exception.AppException;
import com.techmap.classes.ClassActivityPlacementService;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

class PublishedAiLearningTest {
    final QuizRepository quizzes = mock(QuizRepository.class);
    final QuizAttemptRepository attempts = mock(QuizAttemptRepository.class);
    final RoadMapRepository roadmaps = mock(RoadMapRepository.class);
    final QuizAttemptServiceImpl service = new QuizAttemptServiceImpl(quizzes, attempts, new QuizAttemptMapper(),
            new AiPublicationAccess(roadmaps), mock(MongoTemplate.class), mock(ClassRoadmapAllocationService.class),
            mock(LearningRedoRequirementService.class), mock(com.techmap.roadmap.service.impl.VideoQuizGateService.class),
            mock(com.techmap.roadmap.service.impl.ResourceStudyService.class));
    final Quiz quiz;
    PublishedAiLearningTest() {
        var question = Question.builder().questionType(QuestionType.SHORT_ANSWER).questionText("Name the language")
                .correctAnswer("JAVA").explanation("Secret explanation").build(); question.setId("published-q");
        quiz = Quiz.builder().teacherId("teacher").roadmapId("r").visible(true).knowledgeCheckPublicationId("publication")
                .title("Reviewed Java").questions(List.of(question)).build(); quiz.setId("quiz");
        when(quizzes.findByIdAndNotDeleted("quiz")).thenReturn(Optional.of(quiz));
        var roadmap = RoadMap.builder().ownerId("teacher").permissions(List.of(RoadMapAccessPermission.builder().userId("student").permission(ERoadMapPermission.VIEW).build())).build();
        when(roadmaps.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.of(roadmap));
        when(attempts.save(any(QuizAttempt.class))).thenAnswer(i -> { QuizAttempt a=i.getArgument(0); a.setId("attempt");return a; });
        SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("student", "test", List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_STUDENT"))));
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    @Test void learnerStartsWithoutAnswerLeakAndSubmitsShortAnswerUsingConfirmedD03() throws Exception {
        var response = service.startAttemptWithQuestions("quiz", "student", "Demo");
        var json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().writeValueAsString(response);
        assertThat(json).doesNotContain("correctAnswer", "explanation", "isCorrect", "JAVA", "Secret explanation");
        var saved = org.mockito.ArgumentCaptor.forClass(QuizAttempt.class); verify(attempts).save(saved.capture());
        assertThat(saved.getValue().getQuiz().getKnowledgeCheckPublicationId()).isEqualTo("publication");
        when(attempts.findByIdAndNotDeleted("attempt")).thenReturn(Optional.of(saved.getValue()));
        service.submitAttempt("attempt", SubmitQuizRequest.builder().answers(List.of(AnswerSubmission.builder()
                .questionId("published-q").textAnswer("  java  ").build())).build(), "student");
        assertThat(saved.getValue().getScore()).isEqualByComparingTo("100");
        assertThat(quiz.getQuestions().getFirst().getCorrectAnswer()).isEqualTo("JAVA");
    }
    @Test void outsiderCannotStartOrResumePublishedAiQuiz() {
        assertThatThrownBy(() -> service.startAttempt("quiz", "outsider", "Other")).isInstanceOf(AppException.class);
        assertThatThrownBy(() -> service.startAttemptWithQuestions("quiz", "outsider", "Other")).isInstanceOf(AppException.class);
        verify(attempts, never()).save(any());
    }
    @Test void publishedQuestionCannotBeChangedEvenAfterHidden() {
        quiz.setVisible(false); var questions = mock(QuestionRepository.class);
        var editor = new QuestionServiceImpl(quizzes, questions);
        assertThatThrownBy(() -> editor.createQuestion("quiz", null, "teacher")).isInstanceOf(AppException.class);
        verifyNoInteractions(questions);
    }
    @Test void publishedFlashcardStartsExistingLearningFlowAndCannotBeEdited() {
        var sets = mock(FlashcardSetRepository.class); var sessions = mock(FlashcardStudySessionRepository.class);
        var cards = FlashcardSet.builder().teacherId("teacher").roadmapId("r").knowledgeCheckPublicationId("publication").visible(true)
                .cards(List.of(FlashcardSet.Card.builder().id("published-card").frontContent("JVM").backContent("Virtual machine").orderIndex(0).build())).build(); cards.setId("cards");
        when(sets.findByIdAndDeletedFalse("cards")).thenReturn(Optional.of(cards));
        when(sessions.save(any(FlashcardStudySession.class))).thenAnswer(i -> { FlashcardStudySession session=i.getArgument(0);session.setId("session");return session; });
        var flashcards = new FlashcardService(sets, sessions, roadmaps, mock(RoadmapAssetMutationGuard.class),
                mock(AssetDuplicateRequestService.class), mock(MongoTemplate.class), mock(RoadmapVersionService.class),
                mock(ClassRoadmapAllocationService.class), mock(ClassActivityPlacementService.class));
        var result = flashcards.startSession("cards", "student");
        assertThat(result).isNotNull(); verify(sessions).save(any(FlashcardStudySession.class));
        cards.setVisible(false);
        assertThatThrownBy(() -> flashcards.addCard("cards", null, "teacher")).isInstanceOf(AppException.class);
        assertThatThrownBy(() -> flashcards.deleteSet("cards", "teacher")).isInstanceOf(AppException.class);
        verify(sets, never()).save(any());
    }
}
