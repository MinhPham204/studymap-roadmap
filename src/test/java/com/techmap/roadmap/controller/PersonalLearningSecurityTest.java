package com.techmap.roadmap.controller;

import com.techmap.roadmap.service.impl.ResourceStudyService;
import com.techmap.roadmap.service.impl.NodeCompletionService;
import com.techmap.learning.controller.QuizAttemptController;
import com.techmap.learning.controller.StudentQuizAttemptController;
import com.techmap.learning.controller.FlashcardStudentController;
import com.techmap.learning.service.QuizAttemptService;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.controller.StudentAssignmentController;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.IAssignmentSubmissionService;
import com.techmap.learning.mylearning.MyLearningController;
import com.techmap.learning.mylearning.MyLearningService;
import com.techmap.learning.mylearning.MyLearningAccess;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.controller.RoadmapNodeChatSourceController;
import com.techmap.roadmap.service.NodeContentSourceResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(PersonalLearningSecurityTest.Config.class)
class PersonalLearningSecurityTest {
    @jakarta.annotation.Resource ResourceStudyController resources;
    @jakarta.annotation.Resource NodeCompletionController completion;
    @jakarta.annotation.Resource ResourceStudyService service;
    @jakarta.annotation.Resource QuizAttemptController quizAttempts;
    @jakarta.annotation.Resource StudentQuizAttemptController studentQuizAttempts;
    @jakarta.annotation.Resource FlashcardStudentController flashcards;
    @jakarta.annotation.Resource StudentAssignmentController assignments;
    @jakarta.annotation.Resource MyLearningController myLearning;
    @jakarta.annotation.Resource MyLearningService myLearningService;
    @jakarta.annotation.Resource RoadmapNodeChatSourceController nodeChatSource;
    @jakarta.annotation.Resource MyLearningAccess learningAccess;
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    void role(String role) { SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("learner", "n/a", List.of(new SimpleGrantedAuthority("ROLE_" + role)))); }
    void jwtRole(String role) {
        var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("token").header("alg", "none").subject("learner").build();
        SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(
                jwt, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
    @Test void teacherMayConfirmPersonalButNotUseTeacherRoleToWriteAllocation() {
        role("TEACHER");
        resources.confirmComplete("r", "n", "__node_content__", null, new ResourceStudyController.EventRequest("e"));
        verify(service).confirmComplete("r", "n", "__node_content__", null, "e", "learner");
        assertThatThrownBy(() -> resources.confirmComplete("r", "n", "__node_content__", "allocation", new ResourceStudyController.EventRequest("e"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> completion.reconcile("r", "n", "allocation")).isInstanceOf(AccessDeniedException.class);
    }
    @Test void adminOnlyCannotConfirm() {
        role("ADMIN");
        assertThatThrownBy(() -> resources.confirmComplete("r", "n", "__node_content__", null, new ResourceStudyController.EventRequest("e"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> completion.reconcile("r", "n", null)).isInstanceOf(AccessDeniedException.class);
    }
    @Test void teacherMayUsePersonalQuizAndFlashcardControllers() {
        role("TEACHER");
        quizAttempts.startAttempt("quiz");
        studentQuizAttempts.startAttempt("quiz", null, null);
        flashcards.start("set", null, null);
        assignments.getWorkspace("roadmap", null, null, 1, 20);
        verify(quizAttemptService).startAttempt(eq("quiz"), eq("learner"), anyString());
        verify(quizAttemptService).startAttemptWithQuestions(eq("quiz"), eq("learner"), anyString(), isNull(), isNull());
        verify(flashcardService).startSession("set", "learner", null, null);
        verify(assignmentService).getStudentWorkspace("roadmap", 1, 20, null, null);
    }
    @Test void adminOnlyCannotUsePersonalActivityControllers() {
        role("ADMIN");
        assertThatThrownBy(() -> quizAttempts.startAttempt("quiz")).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> studentQuizAttempts.startAttempt("quiz", null, null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> flashcards.start("set", null, null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> assignments.getWorkspace("roadmap", null, null, 1, 20)).isInstanceOf(AccessDeniedException.class);
    }
    @Test void studentsAndTeachersCanStartPersonalOrAllocationLearningButAdminCannot() {
        jwtRole("STUDENT");
        myLearning.start("roadmap", "allocation");
        verify(myLearningService).startRoadmap("learner", "roadmap", "allocation");
        clearInvocations(myLearningService);
        jwtRole("TEACHER");
        myLearning.start("roadmap", null);
        verify(myLearningService).startRoadmap("learner", "roadmap", null);
        clearInvocations(myLearningService);
        jwtRole("ADMIN");
        assertThatThrownBy(() -> myLearning.start("roadmap", null)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(myLearningService);
    }
    @Test void publishedNodeChatIsForLearnersAndUsesTheAuthorizedPublishedSource() {
        var published = RoadmapPublishedResponse.builder().name("Published").checkpointSequence(2)
                .nodes(List.of(Node.builder().nodeId("n").content("lesson").build())).build();
        when(learningAccess.load("learner", "roadmap", null)).thenReturn(new MyLearningAccess.Source(published, null));
        jwtRole("STUDENT");
        nodeChatSource.publishedSource("roadmap", "n");
        verify(learningAccess).load("learner", "roadmap", null);
        clearInvocations(learningAccess);
        jwtRole("ADMIN");
        assertThatThrownBy(() -> nodeChatSource.publishedSource("roadmap", "n")).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(learningAccess);
    }
    @jakarta.annotation.Resource QuizAttemptService quizAttemptService;
    @jakarta.annotation.Resource FlashcardService flashcardService;
    @jakarta.annotation.Resource IAssignmentService assignmentService;
    @Configuration @EnableMethodSecurity static class Config {
        @Bean ResourceStudyService service() { return mock(ResourceStudyService.class); }
        @Bean NodeCompletionService nodeCompletionService() { return mock(NodeCompletionService.class); }
        @Bean QuizAttemptService quizAttemptService() { return mock(QuizAttemptService.class); }
        @Bean FlashcardService flashcardService() { return mock(FlashcardService.class); }
        @Bean IAssignmentService assignmentService() { return mock(IAssignmentService.class); }
        @Bean IAssignmentSubmissionService assignmentSubmissionService() { return mock(IAssignmentSubmissionService.class); }
        @Bean MyLearningService myLearningService() { return mock(MyLearningService.class); }
        @Bean MyLearningAccess learningAccess() { return mock(MyLearningAccess.class); }
        @Bean RoadMapRepository roadMapRepository() { return mock(RoadMapRepository.class); }
        @Bean ResourceStudyController resources(ResourceStudyService service) { return new ResourceStudyController(service); }
        @Bean NodeCompletionController completion(NodeCompletionService service) { return new NodeCompletionController(service); }
        @Bean QuizAttemptController quizAttempts(QuizAttemptService service) { return new QuizAttemptController(service); }
        @Bean StudentQuizAttemptController studentQuizAttempts(QuizAttemptService service) { return new StudentQuizAttemptController(service); }
        @Bean FlashcardStudentController flashcards(FlashcardService service) { return new FlashcardStudentController(service); }
        @Bean StudentAssignmentController assignments(IAssignmentService service, IAssignmentSubmissionService submissions) { return new StudentAssignmentController(service, submissions); }
        @Bean MyLearningController myLearning(MyLearningService service) { return new MyLearningController(service); }
        @Bean NodeContentSourceResolver nodeContentSourceResolver() { return mock(NodeContentSourceResolver.class); }
        @Bean RoadmapNodeChatSourceController nodeChatSource(RoadMapRepository repository, MyLearningAccess access,
                NodeContentSourceResolver sources) {
            return new RoadmapNodeChatSourceController(repository, access, sources);
        }
    }
}
