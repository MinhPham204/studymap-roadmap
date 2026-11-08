package com.techmap.learning.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techmap.learning.dto.response.QuizAnalyticsResponse;
import com.techmap.learning.service.QuizAnalyticsService;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class QuizAnalyticsControllerTest {
  private final QuizAnalyticsService service = mock(QuizAnalyticsService.class);
  private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new QuizAnalyticsController(service)).build();

  private static void authenticateAs(String userId, String role) {
    Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject(userId).build();
    SecurityContextHolder.getContext().setAuthentication(
        new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority(role))));
  }

  @BeforeEach
  void teacher() {
    authenticateAs("teacher-1", "ROLE_TEACHER");
  }

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void theUserComesFromTheTokenAndTheParametersAreForwarded() throws Exception {
    when(service.analyze(anyString(), any(), anyString())).thenReturn(QuizAnalyticsResponse.builder().quizId("quiz-1").build());

    mvc.perform(get("/api/v1/quizzes/quiz-1/analytics").param("allocationId", "alloc-1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.code").value(1000))
        .andExpect(jsonPath("$.result.quizId").value("quiz-1"));
    verify(service).analyze("quiz-1", "alloc-1", "teacher-1");

    mvc.perform(get("/learning/api/v1/quizzes/quiz-1/analytics")).andExpect(status().isOk());
    verify(service).analyze(org.mockito.ArgumentMatchers.eq("quiz-1"), isNull(), org.mockito.ArgumentMatchers.eq("teacher-1"));
  }

  @Test
  void aSharedAppExceptionBecomesItsOwnStatusAndCodeNotAServerError() throws Exception {
    com.techmap.shared.exception.ErrorCode denied = com.techmap.shared.exception.ErrorCode.CANNOT_ACCESS_RESOURCE;
    when(service.analyze(anyString(), any(), anyString())).thenThrow(new com.techmap.shared.exception.AppException(denied));

    mvc.perform(get("/api/v1/quizzes/quiz-1/analytics").param("allocationId", "alloc-1"))
        .andExpect(status().is(denied.getStatusCode().value()))
        .andExpect(jsonPath("$.code").value(denied.getCode()));
  }

  @Test
  void aLearningAppExceptionBecomesItsOwnStatusAndCode() throws Exception {
    com.techmap.learning.exception.ErrorCode missing = com.techmap.learning.exception.ErrorCode.QUIZ_NOT_FOUND;
    when(service.analyze(anyString(), any(), anyString())).thenThrow(new com.techmap.learning.exception.AppException(missing));

    mvc.perform(get("/api/v1/quizzes/ghost/analytics"))
        .andExpect(status().is(missing.getStatusCode().value()))
        .andExpect(jsonPath("$.code").value(missing.getCode()));
  }

  @Test
  void anAccessDeniedFromMethodSecurityIsForbidden() throws Exception {
    when(service.analyze(anyString(), any(), anyString())).thenThrow(new AccessDeniedException("no"));

    mvc.perform(get("/api/v1/quizzes/quiz-1/analytics")).andExpect(status().isForbidden());
  }

  @Test
  void aStudentIsRefusedByTheRealMethodSecurityRuleAndNeverReachesTheService() {
    ProxyFactory factory = new ProxyFactory(new QuizAnalyticsController(service));
    factory.setProxyTargetClass(true);
    factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
    QuizAnalyticsController secured = (QuizAnalyticsController) factory.getProxy();

    authenticateAs("student-1", "ROLE_STUDENT");
    assertThatThrownBy(() -> secured.analytics("quiz-1", null)).isInstanceOf(AccessDeniedException.class);
    org.mockito.Mockito.verifyNoInteractions(service);

    authenticateAs("teacher-1", "ROLE_TEACHER");
    when(service.analyze(anyString(), any(), anyString())).thenReturn(QuizAnalyticsResponse.builder().build());
    assertThat(secured.analytics("quiz-1", null).getCode()).isEqualTo(1000);
  }
}
