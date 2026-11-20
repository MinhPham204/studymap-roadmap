package com.techmap.learning.service;

import com.techmap.learning.dto.request.AutoSaveAttemptRequest;
import com.techmap.learning.dto.request.SubmitQuizRequest;
import com.techmap.learning.dto.response.GetQuizAttemptActiveResponse;
import com.techmap.learning.dto.response.QuizAttemptResponse;
import com.techmap.learning.dto.response.QuizAttemptStatusResponse;
import com.techmap.learning.dto.response.QuizAttemptSummaryResponse;
import com.techmap.learning.dto.response.QuizStatisticsResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;

/**
 * Service interface for Quiz Attempt operations.
 * Provides methods for students to take quizzes and teachers to view results.
 */
public interface QuizAttemptService {

  /**
   * Start a new quiz attempt for a student.
   * <p>
   * Validates that:
   * <ul>
   * <li>Quiz exists and is visible (published)</li>
   * <li>Quiz is within availability window (startDate/endDate)</li>
   * <li>Student has not exceeded maxAttempts</li>
   * <li>Student has no in-progress (unsubmitted) attempt for this quiz</li>
   * </ul>
   *
   * @param quizId      the ID of the quiz to attempt
   * @param studentId   the ID of the student (from JWT subject)
   * @param studentName the name of the student (from JWT claims)
   * @return QuizAttemptResponse with attempt details and quiz questions
   * @throws com.techmap.learning.exception.AppException with appropriate
   *                                                     error code:
   *                                                     <ul>
   *                                                     <li>QUIZ_NOT_FOUND
   *                                                     (3501) - Quiz does
   *                                                     not exist</li>
   *                                                     <li>QUIZ_NOT_AVAILABLE
   *                                                     (3520) - Quiz is not
   *                                                     visible</li>
   *                                                     <li>QUIZ_NOT_STARTED
   *                                                     (3521) - Quiz has
   *                                                     not started yet</li>
   *                                                     <li>QUIZ_EXPIRED
   *                                                     (3522) - Quiz has
   *                                                     ended</li>
   *                                                     <li>MAX_ATTEMPTS_EXCEEDED
   *                                                     (3523) - Student has
   *                                                     reached max
   *                                                     attempts</li>
   *                                                     <li>ATTEMPT_IN_PROGRESS
   *                                                     (3524) - An
   *                                                     unsubmitted attempt
   *                                                     exists</li>
   *                                                     </ul>
   */
  QuizAttemptResponse startAttempt(String quizId, String studentId, String studentName);

  /**
   * Submit a quiz attempt with student's answers.
   * <p>
   * Evaluates each answer for correctness, calculates the score on a fixed
   * 100-point scale, and marks the attempt as passed only when the final score
   * reaches 100.
   *
   * @param attemptId the ID of the attempt to submit
   * @param request   the submission request containing answers
   * @param studentId the ID of the student (for ownership validation)
   * @return QuizAttemptResponse with score, pass/fail status, and answer feedback
   * @throws com.techmap.learning.exception.AppException with appropriate
   *                                                     error code:
   *                                                     <ul>
   *                                                     <li>ATTEMPT_NOT_FOUND
   *                                                     (3525) - Attempt
   *                                                     does not exist</li>
   *                                                     <li>ACCESS_DENIED
   *                                                     (3002) - Student
   *                                                     does not own the
   *                                                     attempt</li>
   *                                                     <li>ATTEMPT_ALREADY_SUBMITTED
   *                                                     (3526) - Attempt was
   *                                                     already
   *                                                     submitted</li>
   *                                                     </ul>
   */
  QuizAttemptResponse submitAttempt(String attemptId, SubmitQuizRequest request, String studentId);

  /**
   * Get attempt details by ID.
   * <p>
   * Access control:
   * <ul>
   * <li>Students can view their own attempts</li>
   * <li>Teachers can view attempts for quizzes they own</li>
   * </ul>
   *
   * @param attemptId the ID of the attempt
   * @param userId    the ID of the requesting user (student or teacher)
   * @param isTeacher whether the requesting user is a teacher
   * @return QuizAttemptResponse with full details including answers
   * @throws com.techmap.learning.exception.AppException with appropriate
   *                                                     error code:
   *                                                     <ul>
   *                                                     <li>ATTEMPT_NOT_FOUND
   *                                                     (3525) - Attempt
   *                                                     does not exist</li>
   *                                                     <li>ACCESS_DENIED
   *                                                     (3002) - User does
   *                                                     not have access to
   *                                                     this attempt</li>
   *                                                     </ul>
   */
  QuizAttemptResponse getAttemptById(String attemptId, String userId, boolean isTeacher);

  /**
   * Get all attempts by a student for a specific quiz.
   *
   * @param quizId    the ID of the quiz
   * @param studentId the ID of the student
   * @return list of attempt summaries ordered by attemptNumber descending
   */
  List<QuizAttemptSummaryResponse> getStudentAttemptsForQuiz(String quizId, String studentId);

  /**
   * Get all attempts by a student across all quizzes with pagination.
   *
   * @param studentId the ID of the student
   * @param pageable  pagination information
   * @return page of attempt summaries ordered by startedAt descending
   */
  Page<QuizAttemptSummaryResponse> getAllStudentAttempts(String studentId, Pageable pageable);

  /**
   * Get all attempts for a quiz (teacher view).
   * <p>
   * Validates that the requesting teacher owns the quiz.
   *
   * @param quizId    the ID of the quiz
   * @param teacherId the ID of the teacher (for ownership validation)
   * @param pageable  pagination information
   * @return page of attempt summaries
   * @throws com.techmap.learning.exception.AppException with appropriate
   *                                                     error code:
   *                                                     <ul>
   *                                                     <li>QUIZ_NOT_FOUND
   *                                                     (3501) - Quiz does
   *                                                     not exist</li>
   *                                                     <li>QUIZ_NOT_OWNED
   *                                                     (3509) - Teacher
   *                                                     does not own the
   *                                                     quiz</li>
   *                                                     </ul>
   */
  Page<QuizAttemptSummaryResponse> getQuizAttempts(String quizId, String teacherId, Pageable pageable);

  /** Get submitted attempts with answer details for teacher analytics. */
  List<QuizAttemptResponse> getQuizResults(String quizId, String teacherId);

  /**
   * Get performance statistics for a quiz (teacher view).
   * <p>
   * Validates that the requesting teacher owns the quiz.
   *
   * @param quizId    the ID of the quiz
   * @param teacherId the ID of the teacher (for ownership validation)
   * @return QuizStatisticsResponse with aggregated statistics
   * @throws com.techmap.learning.exception.AppException with appropriate
   *                                                     error code:
   *                                                     <ul>
   *                                                     <li>QUIZ_NOT_FOUND
   *                                                     (3501) - Quiz does
   *                                                     not exist</li>
   *                                                     <li>QUIZ_NOT_OWNED
   *                                                     (3509) - Teacher
   *                                                     does not own the
   *                                                     quiz</li>
   *                                                     </ul>
   */
  QuizStatisticsResponse getQuizStatistics(String quizId, String teacherId);

  // ==================== New Frontend-Aligned Methods ====================

  /**
   * Check for an active (in-progress) attempt for a quiz.
   * Returns RESUME mode with full attempt state if exists, NEW mode otherwise.
   *
   * @param quizId    the quiz ID
   * @param studentId the student ID
   * @return GetQuizAttemptActiveResponse with mode and optional attempt status
   */
  GetQuizAttemptActiveResponse getActiveAttempt(String quizId, String studentId);

  /**
   * Check if a specific attempt is still active (in-progress and not expired).
   * Returns CONTINUE mode with full attempt state if active, START mode
   * otherwise.
   *
   * @param attemptId the attempt ID
   * @param studentId the student ID
   * @return GetQuizAttemptActiveResponse with mode and optional attempt status
   */
  GetQuizAttemptActiveResponse getActiveAttemptById(String attemptId, String studentId);

  /**
   * Start a new quiz attempt and return full attempt status with questions.
   * Questions are returned WITHOUT correctAnswer, explanation, or isCorrect.
   *
   * @param quizId      the quiz ID
   * @param studentId   the student ID
   * @param studentName the student name
   * @return QuizAttemptStatusResponse with quiz, questions, and attempt metadata
   */
  QuizAttemptStatusResponse startAttemptWithQuestions(String quizId, String studentId, String studentName);
  QuizAttemptStatusResponse startAttemptWithQuestions(String quizId, String studentId, String studentName, String allocationId);
  QuizAttemptStatusResponse startAttemptWithQuestions(String quizId, String studentId, String studentName, String allocationId, String logicalActivityId);

  /**
   * Auto-save attempt progress (answers, flagged questions).
   *
   * @param attemptId the attempt ID
   * @param request   the auto-save request
   * @param studentId the student ID (for ownership validation)
   * @return map with success and savedAt timestamp
   */
  Map<String, Object> autoSaveAttempt(String attemptId, AutoSaveAttemptRequest request, String studentId);

  /**
   * Submit a quiz attempt with answers (frontend-aligned format).
   *
   * @param attemptId the attempt ID
   * @param request   the submission request containing answers
   * @param studentId the student ID (for ownership validation)
   * @return map with success and resultId
   */
  Map<String, Object> submitAttemptFromFrontend(String attemptId, SubmitQuizRequest request, String studentId);

  /**
   * Get the number of attempts a student has made for a quiz.
   *
   * @param quizId    the quiz ID
   * @param studentId the student ID
   * @return attempt count
   */
  int getAttemptCount(String quizId, String studentId);
  int getAttemptCount(String quizId, String studentId, String allocationId);
  int getAttemptCount(String quizId, String studentId, String allocationId, String logicalActivityId);

  GetQuizAttemptActiveResponse getActiveAttempt(String quizId, String studentId, String allocationId);
  GetQuizAttemptActiveResponse getActiveAttempt(String quizId, String studentId, String allocationId, String logicalActivityId);
  GetQuizAttemptActiveResponse getHistoricalActiveAttempt(String quizId, String studentId, String allocationId, String roadmapVersionId);

  List<QuizAttemptSummaryResponse> getStudentAttemptsForQuiz(String quizId, String studentId, String allocationId);
  List<QuizAttemptSummaryResponse> getStudentAttemptsForQuiz(String quizId, String studentId, String allocationId, String logicalActivityId);

  /**
   * Get the full attempt status including quiz info, student-safe questions,
   * saved answers, flagged questions, and time remaining.
   * Questions are returned WITHOUT correctAnswer, explanation, or isCorrect.
   *
   * @param attemptId the attempt ID
   * @param studentId the student ID (for ownership validation)
   * @return QuizAttemptStatusResponse matching frontend QuizAttemptStatus
   *         interface
   * @throws com.techmap.learning.exception.AppException with error code:
   *                                                     ATTEMPT_NOT_FOUND
   *                                                     (3525) - Attempt
   *                                                     does not exist
   *                                                     ACCESS_DENIED (3002)
   *                                                     - Student does not
   *                                                     own the attempt
   */
  QuizAttemptStatusResponse getAttemptStatus(String attemptId, String studentId);
}
