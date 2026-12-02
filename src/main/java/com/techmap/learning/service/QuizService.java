package com.techmap.learning.service;

import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.DuplicateContentRequest;
import com.techmap.learning.dto.request.QuizFilterParams;
import com.techmap.learning.dto.request.UpdateQuizRequest;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.dto.response.QuizListResponse;
import com.techmap.learning.dto.response.QuizSummaryResponse;
import org.springframework.data.domain.Pageable;
import java.util.List;

/**
 * Service interface for Quiz management operations.
 */
public interface QuizService {

  /**
   * Create a new quiz for a teacher.
   *
   * @param request   the quiz creation request
   * @param teacherId the ID of the teacher creating the quiz
   * @return detail response of the created quiz
   */
  QuizDetailResponse createQuiz(CreateQuizRequest request, String teacherId);

  QuizDetailResponse createLibraryQuiz(String title, String description, Integer durationMinutes, Integer maxAttempts, String teacherId);
  QuizDetailResponse createLibraryQuiz(String title, String description, Integer durationMinutes, Integer maxAttempts,
      Integer passingScore, String teacherId);

  /** Creates an unscoped, unlisted draft Quiz for atomic Draft attachment creation. */
  QuizDetailResponse createDraftQuiz(CreateQuizRequest request, String teacherId);

  QuizDetailResponse duplicateQuiz(String quizId, DuplicateContentRequest request, String teacherId);

  /**
   * Toggle the visibility of a quiz.
   *
   * @param quizId    the ID of the quiz
   * @param visible   the new visibility status
   * @param teacherId the ID of the teacher (for ownership validation)
   * @return detail response with updated visibility
   */
  QuizDetailResponse toggleVisibility(String quizId, boolean visible, String teacherId);

  /**
   * Delete a quiz (soft delete).
   *
   * @param quizId    the ID of the quiz to delete
   * @param teacherId the ID of the teacher (for ownership validation)
   */
  void deleteQuiz(String quizId, String teacherId);

  /**
   * Get quiz by ID with full details including questions.
   * Only the quiz owner (teacher) can access the full details.
   *
   * @param quizId    the ID of the quiz
   * @param teacherId the ID of the teacher (for ownership validation)
   * @return detailed quiz response including questions
   */
  QuizDetailResponse getQuizById(String quizId, String teacherId);

  /**
   * Get a paginated list of quizzes owned by the teacher with optional filtering.
   *
   * @param teacherId the ID of the teacher
   * @param params    filter parameters (roadmapId, visible, search)
   * @param pageable  pagination information
   * @return paginated list of quiz summaries
   */
  QuizListResponse getMyQuizzes(String teacherId, QuizFilterParams params, Pageable pageable);

  /**
   * Update quiz details. Only quizzes in DRAFT status can be updated.
   *
   * @param quizId    the ID of the quiz to update
   * @param request   the update request with fields to modify
   * @param teacherId the ID of the teacher (for ownership validation)
   * @return detailed response of the updated quiz
   */
  QuizDetailResponse updateQuiz(String quizId, UpdateQuizRequest request, String teacherId);

  /**
   * Get a paginated list of available quizzes for a student.
   * Resolves direct roadmap access or validates class allocation membership,
   * then queries for visible, non-deleted quizzes on the authorized roadmap.
   *
   * @param studentId the student's user ID
   * @param allocationId optional class allocation identity for class-assigned roadmaps
   * @param pageable     pagination information
   * @return paginated list of available quizzes
   */
  QuizListResponse getAvailableQuizzes(String studentId, String roadmapId, String nodeId, String allocationId, Pageable pageable);

  /** Backward-compatible non-class lookup. */
  default QuizListResponse getAvailableQuizzes(String studentId, String roadmapId, String nodeId, Pageable pageable) {
    return getAvailableQuizzes(studentId, roadmapId, nodeId, null, pageable);
  }

  /**
   * Get visible quizzes attached to a specific node (student-facing).
   *
   * @param nodeId    the node ID
   * @param studentId the student's user ID (reserved for future access checks)
   * @return list of visible quiz detail responses for that node
   */
  List<QuizDetailResponse> getVisibleQuizzesByNode(String nodeId, String studentId);

  default List<QuizDetailResponse> getVisibleQuizzesByNode(
      String nodeId, String studentId, String roadmapId, String allocationId, String roadmapVersionId) {
    return getVisibleQuizzesByNode(nodeId, studentId);
  }
}

