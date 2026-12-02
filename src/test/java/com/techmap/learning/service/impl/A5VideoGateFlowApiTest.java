package com.techmap.learning.service.impl;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.controller.QuizAttemptController;
import com.techmap.learning.controller.StudentQuizAttemptController;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.exception.GlobalExceptionHandler;
import com.techmap.learning.knowledgecheck.AiPublicationAccess;
import com.techmap.learning.mapper.QuizAttemptMapper;
import com.techmap.learning.repository.QuizAttemptRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.service.LearningRedoRequirementService;
import com.techmap.learning.dto.response.QuizAttemptResponse;
import com.techmap.learning.dto.response.QuizAttemptStatusResponse;
import com.techmap.roadmap.service.impl.ResourceStudyService;
import com.techmap.roadmap.service.impl.VideoQuizGateService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Exercises the Quiz start HTTP routes through the real attempt service and gate check. */
class A5VideoGateFlowApiTest {
    private static final String[] START_PATHS = {
            "/api/v1/quizzes/quiz-gated/attempts/start",
            "/api/v1/quizzes/quiz-gated/attempts"
    };

    @AfterEach
    void clearSecurityContext() { SecurityContextHolder.clearContext(); }

    @ParameterizedTest
    @ValueSource(longs = {7199, 7200, 7201})
    void bothStartRoutesEnforceEightyPercentAtTheHttpBoundary(long maxWatchedMillis) throws Exception {
        for (String path : START_PATHS) {
            var fixture = fixture(maxWatchedMillis);
            var result = fixture.mvc().perform(post(path));
            if (maxWatchedMillis < 7200) {
                result.andExpect(status().isConflict())
                        .andExpect(jsonPath("$.code").value(3529))
                        .andExpect(jsonPath("$.result[0].resourceId").value("video"));
                verify(fixture.attempts(), never()).save(any());
            } else {
                result.andExpect(status().isCreated());
                verify(fixture.attempts()).save(any());
            }
        }
    }

    private record Fixture(MockMvc mvc, QuizAttemptRepository attempts) { }

    private Fixture fixture(long maxWatchedMillis) {
        QuizRepository quizzes = mock(QuizRepository.class);
        QuizAttemptRepository attempts = mock(QuizAttemptRepository.class);
        QuizAttemptMapper mapper = mock(QuizAttemptMapper.class);
        MongoTemplate mongo = mock(MongoTemplate.class);
        VideoQuizGateService gate = mock(VideoQuizGateService.class);
        ResourceStudyService study = mock(ResourceStudyService.class);

        Quiz quiz = Quiz.builder().roadmapId("roadmap").visible(true).title("Quiz").questions(List.of()).build();
        quiz.setId("quiz-gated");
        when(quizzes.findByIdAndNotDeleted("quiz-gated")).thenReturn(Optional.of(quiz));
        when(gate.requirements("roadmap", "quiz-gated", null)).thenReturn(List.of(
                new VideoQuizGateService.RequiredVideo("node", "video", "Lesson video", 9000)));
        when(study.get("roadmap", "node", "video", null, "student")).thenReturn(
                new ResourceStudyService.Evidence("revision", null,
                        maxWatchedMillis >= 7200 ? java.time.Instant.EPOCH : null, null, null,
                        maxWatchedMillis >= 7200 ? "VIDEO_SEQUENTIAL" : null,
                        0, null, false, null, maxWatchedMillis, 9000, true, maxWatchedMillis));
        when(attempts.findInProgressAttempt("quiz-gated", "student")).thenReturn(Optional.empty());
        when(attempts.countByQuizIdAndStudentId("quiz-gated", "student")).thenReturn(0);
        when(attempts.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toJson(any())).thenReturn("{}");
        when(mapper.toResponse(any(), eq(false))).thenReturn(QuizAttemptResponse.builder().build());
        when(mapper.toAttemptStatusResponse(any())).thenReturn(QuizAttemptStatusResponse.builder().build());

        QuizAttemptServiceImpl service = new QuizAttemptServiceImpl(quizzes, attempts, mapper,
                mock(AiPublicationAccess.class), mongo, mock(ClassRoadmapAllocationService.class),
                mock(LearningRedoRequirementService.class), gate, study);
        var jwt = Jwt.withTokenValue("test").header("alg", "none")
                .subject("student").claim("name", "Student").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new StudentQuizAttemptController(service),
                new QuizAttemptController(service)).setControllerAdvice(new GlobalExceptionHandler()).build();
        return new Fixture(mvc, attempts);
    }
}
