package com.techmap.learning.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.techmap.learning.exception.GlobalExceptionHandler;
import com.techmap.learning.exception.VideoGateException;
import com.techmap.learning.service.QuizAttemptService;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class A5VideoGateApiTest {
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void bothStartApisReturnBusinessErrorAndMissingVideoData() throws Exception {
        QuizAttemptService attempts = mock(QuizAttemptService.class);
        var missing = new VideoGateException(List.of(
                new VideoGateException.MissingVideo("video-1", "Lesson video", 7199, 9000)));
        when(attempts.startAttemptWithQuestions(eq("quiz"), anyString(), anyString(), eq("allocation"), isNull()))
                .thenThrow(missing);
        when(attempts.startAttempt(eq("quiz"), anyString(), anyString())).thenThrow(missing);
        var jwt = Jwt.withTokenValue("test").header("alg", "none")
                .subject("student").claim("name", "Student").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        var mvc = MockMvcBuilders.standaloneSetup(new StudentQuizAttemptController(attempts),
                new QuizAttemptController(attempts)).setControllerAdvice(new GlobalExceptionHandler()).build();

        mvc.perform(post("/api/v1/quizzes/quiz/attempts/start?allocationId=allocation"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(3529))
                .andExpect(jsonPath("$.result[0].resourceId").value("video-1"))
                .andExpect(jsonPath("$.result[0].maxWatchedMillis").value(7199));
        mvc.perform(post("/api/v1/quizzes/quiz/attempts"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(3529))
                .andExpect(jsonPath("$.result[0].durationMillis").value(9000));
    }
}
