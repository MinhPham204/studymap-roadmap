package com.techmap.learning.controller;

import com.techmap.learning.dto.ApiResponse;
import com.techmap.learning.dto.request.SubmitQuizRequest;
import com.techmap.learning.dto.response.QuizAttemptResponse;
import com.techmap.learning.dto.response.QuizAttemptSummaryResponse;
import com.techmap.learning.dto.response.QuizStatisticsResponse;
import com.techmap.learning.service.QuizAttemptService;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import com.techmap.shared.utils.AuthenticationUtil;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;


/**
 * REST controller for Quiz Attempt operations.
 * Provides endpoints for students to take quizzes and teachers to view results.
 */
@RestController
@RequestMapping({"/api/v1", "/learning/api/v1"})
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class QuizAttemptController {

  QuizAttemptService quizAttemptService;

  // ==================== Student Endpoints ====================

  /**
   * Start a new quiz attempt.
   *
   * @param quizId the ID of the quiz to attempt
   * @param jwt    the authenticated student's JWT token
   * @return the created attempt with quiz questions
   */
  @PostMapping("/quizzes/{quizId}/attempts")
  @PreAuthorize("hasAnyRole('STUDENT', 'TEACHER')")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<QuizAttemptResponse> startAttempt(
      @PathVariable String quizId) {
    String studentId = AuthenticationUtil.getUserIdFromToken();
    String studentName = AuthenticationUtil.getUserNameFromToken();

    QuizAttemptResponse response = quizAttemptService.startAttempt(quizId, studentId, studentName);
    return ApiResponse.<QuizAttemptResponse>builder()
        .code(1000)
        .message("Quiz attempt started successfully")
        .result(response)
        .build();
  }

  /**
   * Submit a quiz attempt with answers.
   *
   * @param attemptId the ID of the attempt to submit
   * @param request   the submission request with answers
   * @param jwt       the authenticated student's JWT token
   * @return the submitted attempt with score and feedback
   */
  @PutMapping("/attempts/{attemptId}/submit")
  @PreAuthorize("hasAnyRole('STUDENT', 'TEACHER')")
  public ApiResponse<QuizAttemptResponse> submitAttempt(
      @PathVariable String attemptId,
      @Valid @RequestBody SubmitQuizRequest request) {
    String studentId = AuthenticationUtil.getUserIdFromToken();

    QuizAttemptResponse response = quizAttemptService.submitAttempt(attemptId, request, studentId);
    return ApiResponse.<QuizAttemptResponse>builder()
        .code(1000)
        .message("Quiz attempt submitted successfully")
        .result(response)
        .build();
  }

  /**
   * Get attempt details by ID.
   * Students can view their own attempts, teachers can view attempts for their
   * quizzes.
   *
   * @param attemptId the ID of the attempt
   * @param jwt       the authenticated user's JWT token
   * @return the attempt details with answers
   */
  @GetMapping("/attempts/{attemptId}")
  @PreAuthorize("hasAnyRole('STUDENT', 'TEACHER')")
  public ApiResponse<QuizAttemptResponse> getAttemptById(
      @PathVariable String attemptId) {
    String userId = AuthenticationUtil.getUserIdFromToken();
    boolean isTeacher = AuthenticationUtil.hasRole("TEACHER");

    QuizAttemptResponse response = quizAttemptService.getAttemptById(attemptId, userId, isTeacher);
    return ApiResponse.<QuizAttemptResponse>builder()
        .code(1000)
        .message("Attempt retrieved successfully")
        .result(response)
        .build();
  }

  // ==================== Teacher Endpoints ====================

  /**
   * Get all attempts for a quiz (teacher view).
   *
   * @param quizId  the ID of the quiz
   * @param page    page number (default: 0)
   * @param size    page size (default: 10)
   * @param sortBy  sort field (default: submittedAt)
   * @param sortDir sort direction (default: desc)
   * @param jwt     the authenticated teacher's JWT token
   * @return paginated list of attempt summaries
   */
  @GetMapping("/quizzes/{quizId}/attempts")
  @PreAuthorize("hasRole('TEACHER')")
  public ApiResponse<Page<QuizAttemptSummaryResponse>> getQuizAttempts(
      @PathVariable String quizId,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "submittedAt") String sortBy,
      @RequestParam(defaultValue = "desc") String sortDir) {
    String teacherId = AuthenticationUtil.getUserIdFromToken();

    Sort sort = sortDir.equalsIgnoreCase("asc")
        ? Sort.by(sortBy).ascending()
        : Sort.by(sortBy).descending();
    Pageable pageable = PageRequest.of(page, size, sort);

    Page<QuizAttemptSummaryResponse> response = quizAttemptService.getQuizAttempts(quizId, teacherId, pageable);
    return ApiResponse.<Page<QuizAttemptSummaryResponse>>builder()
        .code(1000)
        .message("Quiz attempts retrieved successfully")
        .result(response)
        .build();
  }

  /** Get submitted attempts, including answer details, for teacher analytics. */
  @GetMapping("/quizzes/{quizId}/results")
  @PreAuthorize("hasRole('TEACHER')")
  public ApiResponse<List<QuizAttemptResponse>> getQuizResults(@PathVariable String quizId) {
    String teacherId = AuthenticationUtil.getUserIdFromToken();
    List<QuizAttemptResponse> response = quizAttemptService.getQuizResults(quizId, teacherId);
    return ApiResponse.<List<QuizAttemptResponse>>builder()
        .code(1000)
        .message("Quiz results retrieved successfully")
        .result(response)
        .build();
  }

  /**
   * Get quiz performance statistics (teacher view).
   *
   * @param quizId the ID of the quiz
   * @param jwt    the authenticated teacher's JWT token
   * @return quiz statistics
   */
  @GetMapping("/quizzes/{quizId}/statistics")
  @PreAuthorize("hasRole('TEACHER')")
  public ApiResponse<QuizStatisticsResponse> getQuizStatistics(
      @PathVariable String quizId) {
    String teacherId = AuthenticationUtil.getUserIdFromToken();

    QuizStatisticsResponse response = quizAttemptService.getQuizStatistics(quizId, teacherId);
    return ApiResponse.<QuizStatisticsResponse>builder()
        .code(1000)
        .message("Quiz statistics retrieved successfully")
        .result(response)
        .build();
  }

}


