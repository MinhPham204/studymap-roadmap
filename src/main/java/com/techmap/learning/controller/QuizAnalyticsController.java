package com.techmap.learning.controller;

import com.techmap.learning.dto.response.QuizAnalyticsResponse;
import com.techmap.learning.service.QuizAnalyticsService;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only score and question statistics for one scope of a quiz (change add-quiz-score-analytics).
 *
 * <p>The shared exception advice only covers a fixed list of controllers, so this controller maps both flavours of
 * {@code AppException} itself instead of letting them become a 500.
 */
@RestController
@RequestMapping({"/api/v1/quizzes", "/learning/api/v1/quizzes"})
@RequiredArgsConstructor
@PreAuthorize("hasRole('TEACHER')")
public class QuizAnalyticsController {
  private final QuizAnalyticsService analytics;

  @GetMapping("/{quizId}/analytics")
  public ApiResponse<QuizAnalyticsResponse> analytics(@PathVariable String quizId,
      @RequestParam(value = "allocationId", required = false) String allocationId) {
    return ApiResponse.<QuizAnalyticsResponse>builder()
        .result(analytics.analyze(quizId, allocationId, AuthenticationUtil.getUserIdFromToken()))
        .build();
  }

  @ExceptionHandler(com.techmap.shared.exception.AppException.class)
  ResponseEntity<ApiResponse<Void>> sharedFailure(com.techmap.shared.exception.AppException failure) {
    ErrorCode code = failure.getErrorCode();
    return ResponseEntity.status(code.getStatusCode())
        .body(ApiResponse.<Void>builder().code(code.getCode()).message(code.getMessage()).build());
  }

  @ExceptionHandler(com.techmap.learning.exception.AppException.class)
  ResponseEntity<ApiResponse<Void>> learningFailure(com.techmap.learning.exception.AppException failure) {
    com.techmap.learning.exception.ErrorCode code = failure.getErrorCode();
    return ResponseEntity.status(code.getStatusCode())
        .body(ApiResponse.<Void>builder().code(code.getCode()).message(code.getMessage()).build());
  }

  @ExceptionHandler(AccessDeniedException.class)
  ResponseEntity<ApiResponse<Void>> denied() {
    ErrorCode code = ErrorCode.FORBIDDEN;
    return ResponseEntity.status(code.getStatusCode())
        .body(ApiResponse.<Void>builder().code(code.getCode()).message(code.getMessage()).build());
  }
}
