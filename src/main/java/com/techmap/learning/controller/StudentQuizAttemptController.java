package com.techmap.learning.controller;

import com.techmap.learning.dto.ApiResponse;
import com.techmap.learning.dto.request.AutoSaveAttemptRequest;
import com.techmap.learning.dto.request.SubmitQuizRequest;
import com.techmap.learning.dto.response.GetQuizAttemptActiveResponse;
import com.techmap.learning.dto.response.QuizAttemptStatusResponse;
import com.techmap.learning.dto.response.QuizAttemptSummaryResponse;
import com.techmap.learning.service.QuizAttemptService;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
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
import java.util.Map;

/**
 * REST controller for student quiz attempt operations.
 * Endpoints aligned with frontend QuizService API calls.
 *
 * Frontend expects:
 * - GET /api/v1/quiz-attempts/active?quizId=...
 * - POST /api/v1/quizzes/{quizId}/attempts/start
 * - PUT /api/v1/quiz-attempts/{attemptId}/auto-save
 * - POST /api/v1/quiz-attempts/{attemptId}/submit
 * - GET /api/v1/quizzes/{quizId}/attempts/count
 */
@RestController
@RequestMapping({"/api/v1", "/learning/api/v1"})
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@PreAuthorize("hasAnyRole('STUDENT', 'TEACHER')")
public class StudentQuizAttemptController {

  QuizAttemptService quizAttemptService;

  /**
   * Start a new quiz attempt. Returns full attempt status with questions.
   * Questions are safe for students (no correctAnswer/explanation/isCorrect).
   * Use this when statusTakeQuiz is START.
   *
   * Frontend: QuizService.startQuizAttempt(quizId)
   * URL: POST /api/v1/quizzes/{quizId}/attempts/start
   */
  @PostMapping("/quizzes/{quizId}/attempts/start")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<QuizAttemptStatusResponse> startAttempt(
      @PathVariable String quizId,
      @RequestParam(required = false) String allocationId, @RequestParam(required = false) String logicalActivityId) {
    String studentId = AuthenticationUtil.getUserIdFromToken();
    String studentName = AuthenticationUtil.getUserNameFromToken();

    QuizAttemptStatusResponse response = quizAttemptService.startAttemptWithQuestions(quizId, studentId, studentName, allocationId, logicalActivityId);
    return ApiResponse.<QuizAttemptStatusResponse>builder()
        .code(1000)
        .message("Quiz attempt started successfully")
        .result(response)
        .build();
  }

  /**
   * Get the full status of a quiz attempt including quiz info and questions.
   * Returns student-safe questions (no correctAnswer, explanation, or isCorrect).
   * Includes saved answers, flagged questions, and time remaining.
   *
   * Use this to load / reload attempt state on the frontend (e.g., page refresh).
   *
   * Frontend: QuizService.getAttemptStatus(attemptId)
   * URL: GET /api/v1/quiz-attempts/{attemptId}/status
   *
   * Response shape matches QuizAttemptStatus:
   * {
   * attemptId, attemptNumber, attemptStatus,
   * quiz: { id, title, description, ... },
   * questions: [{ id, questionText, questionType, orderIndex, points, options: [{
   * id, optionText, orderIndex }] }],
   * currentQuestionIndex, answers: {}, flaggedQuestionIds: [],
   * startTime, timeRemaining
   * }
   */
  @GetMapping("/quiz-attempts/{attemptId}/status")
  public ApiResponse<QuizAttemptStatusResponse> getAttemptStatus(
      @PathVariable String attemptId) {
    String studentId = AuthenticationUtil.getUserIdFromToken();

    QuizAttemptStatusResponse response = quizAttemptService.getAttemptStatus(attemptId, studentId);
    return ApiResponse.<QuizAttemptStatusResponse>builder()
        .code(1000)
        .message("Quiz attempt status retrieved successfully")
        .result(response)
        .build();
  }

  /**
   * Check whether the student has a resumable in-progress attempt for a given
   * quiz.
   * Returns mode=CONTINUE with attempt status when an active attempt exists,
   * or mode=START when no in-progress attempt exists (or the existing one has
   * expired).
   *
   * Frontend: QuizService.getActiveQuizAttempt(quizId)
   * URL: GET /api/v1/quiz-attempts/active?quizId=...
   */
  @GetMapping("/quiz-attempts/active")
  public ApiResponse<GetQuizAttemptActiveResponse> getActiveAttemptByQuizId(
      @RequestParam String quizId,
      @RequestParam(required = false) String allocationId,
      @RequestParam(required = false) String roadmapVersionId, @RequestParam(required = false) String logicalActivityId) {
    String studentId = AuthenticationUtil.getUserIdFromToken();

    GetQuizAttemptActiveResponse response = roadmapVersionId == null || roadmapVersionId.isBlank()
        ? quizAttemptService.getActiveAttempt(quizId, studentId, allocationId, logicalActivityId)
        : quizAttemptService.getHistoricalActiveAttempt(quizId, studentId, allocationId, roadmapVersionId);
    return ApiResponse.<GetQuizAttemptActiveResponse>builder()
        .code(1000)
        .message("Active attempt check completed")
        .result(response)
        .build();
  }

  /**
   * Check whether a specific attempt is still active (in-progress and not
   * expired).
   * Returns mode=CONTINUE with attempt status when the attempt is active,
   * or mode=START when the attempt is submitted or expired.
   *
   * Frontend: QuizService.getActiveAttempt(attemptId)
   * URL: GET /api/v1/quiz-attempts/{attemptId}/active
   */
  @GetMapping("/quiz-attempts/{attemptId}/active")
  public ApiResponse<GetQuizAttemptActiveResponse> getActiveAttempt(
      @PathVariable String attemptId) {
    String studentId = AuthenticationUtil.getUserIdFromToken();

    GetQuizAttemptActiveResponse response = quizAttemptService.getActiveAttemptById(attemptId, studentId);
    return ApiResponse.<GetQuizAttemptActiveResponse>builder()
        .code(1000)
        .message("Active attempt check completed")
        .result(response)
        .build();
  }

  /**
   * Auto-save the student's in-progress quiz answers, flagged questions,
   * and current question index. Called periodically by the frontend and
   * via navigator.sendBeacon on tab close.
   *
   * Frontend: QuizService.autoSaveAttempt(attemptId, payload)
   * URL: PUT /api/v1/quiz-attempts/{attemptId}/auto-save
   */
  @PutMapping("/quiz-attempts/{attemptId}/auto-save")
  public ApiResponse<Map<String, Object>> autoSaveAttempt(
      @PathVariable String attemptId,
      @Valid @RequestBody AutoSaveAttemptRequest request) {
    String studentId = AuthenticationUtil.getUserIdFromToken();

    Map<String, Object> result = quizAttemptService.autoSaveAttempt(attemptId, request, studentId);
    return ApiResponse.<Map<String, Object>>builder()
        .code(1000)
        .message("Attempt auto-saved successfully")
        .result(result)
        .build();
  }

  /**
   * Submit the student's final answers for grading. Calculates score,
   * determines pass/fail, and returns the result ID.
   *
   * Frontend: QuizService.submitAttempt(attemptId, payload)
   * URL: POST /api/v1/quiz-attempts/{attemptId}/submit
   */
  @PostMapping("/quiz-attempts/{attemptId}/submit")
  public ApiResponse<Map<String, Object>> submitAttempt(
      @PathVariable String attemptId,
      @Valid @RequestBody SubmitQuizRequest request) {
    String studentId = AuthenticationUtil.getUserIdFromToken();

    Map<String, Object> result = quizAttemptService.submitAttemptFromFrontend(attemptId, request, studentId);
    return ApiResponse.<Map<String, Object>>builder()
        .code(1000)
        .message("Quiz attempt submitted successfully")
        .result(result)
        .build();
  }

  /**
   * Get all attempts by the authenticated student for a specific quiz.
   *
   * Frontend: QuizService.getStudentAttemptsForQuiz(quizId)
   * URL: GET /api/v1/quizzes/{quizId}/attempts/my
   */
  @GetMapping("/quizzes/{quizId}/attempts/my")
  public ApiResponse<List<QuizAttemptSummaryResponse>> getMyAttemptsForQuiz(
      @PathVariable String quizId,
      @RequestParam(required = false) String allocationId, @RequestParam(required = false) String logicalActivityId) {
    String studentId = AuthenticationUtil.getUserIdFromToken();
    List<QuizAttemptSummaryResponse> result = quizAttemptService.getStudentAttemptsForQuiz(quizId, studentId, allocationId, logicalActivityId);
    return ApiResponse.<List<QuizAttemptSummaryResponse>>builder()
        .code(1000)
        .message("Attempts retrieved successfully")
        .result(result)
        .build();
  }

  /**
   * Get the number of attempts a student has made for a specific quiz.
   *
   * Frontend: QuizService.getAttemptCount(quizId)
   * URL: GET /api/v1/quizzes/{quizId}/attempts/count
   */
  @GetMapping("/quizzes/{quizId}/attempts/count")
  public ApiResponse<Map<String, Object>> getAttemptCount(
      @PathVariable String quizId,
      @RequestParam(required = false) String allocationId, @RequestParam(required = false) String logicalActivityId) {
    String studentId = AuthenticationUtil.getUserIdFromToken();

    int count = quizAttemptService.getAttemptCount(quizId, studentId, allocationId, logicalActivityId);
    return ApiResponse.<Map<String, Object>>builder()
        .code(1000)
        .message("Attempt count retrieved successfully")
        .result(Map.of("count", count))
        .build();
  }
}


