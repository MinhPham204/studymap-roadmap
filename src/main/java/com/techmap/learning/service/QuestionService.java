package com.techmap.learning.service;

import com.techmap.learning.dto.request.BatchCreateQuestionsRequest;
import com.techmap.learning.dto.request.CreateQuestionRequest;
import com.techmap.learning.dto.request.ReorderQuestionsRequest;
import com.techmap.learning.dto.request.SaveQuizContentRequest;
import com.techmap.learning.dto.request.UpdateQuestionRequest;
import com.techmap.learning.dto.response.QuizContentResponse;
import com.techmap.learning.dto.response.QuestionResponse;

import java.util.List;

/**
 * Service interface for Question management operations within quizzes.
 */
public interface QuestionService {

  QuizContentResponse saveQuizContent(String quizId, SaveQuizContentRequest request, String teacherId);

  /**
   * Create a new question in a quiz.
   *
   * @param quizId    the ID of the quiz
   * @param request   the question creation request
   * @param teacherId the ID of the teacher (for ownership validation)
   * @return the created question response
   */
  QuestionResponse createQuestion(String quizId, CreateQuestionRequest request, String teacherId);

  /**
   * Get a question by ID within a quiz.
   *
   * @param quizId     the ID of the quiz
   * @param questionId the ID of the question
   * @param teacherId  the ID of the teacher (for ownership validation)
   * @return the question response
   */
  QuestionResponse getQuestionById(String quizId, String questionId, String teacherId);

  /**
   * Get all questions for a quiz.
   *
   * @param quizId    the ID of the quiz
   * @param teacherId the ID of the teacher (for ownership validation)
   * @return list of question responses ordered by orderIndex
   */
  List<QuestionResponse> getQuestionsByQuizId(String quizId, String teacherId);

  /**
   * Update an existing question in a quiz.
   *
   * @param quizId     the ID of the quiz
   * @param questionId the ID of the question to update
   * @param request    the update request with fields to modify
   * @param teacherId  the ID of the teacher (for ownership validation)
   * @return the updated question response
   */
  QuestionResponse updateQuestion(String quizId, String questionId, UpdateQuestionRequest request, String teacherId);

  /**
   * Delete a question from a quiz (soft delete).
   *
   * @param quizId     the ID of the quiz
   * @param questionId the ID of the question to delete
   * @param teacherId  the ID of the teacher (for ownership validation)
   */
  void deleteQuestion(String quizId, String questionId, String teacherId);

  /**
   * Reorder questions within a quiz.
   *
   * @param quizId    the ID of the quiz
   * @param request   the reorder request with ordered question IDs
   * @param teacherId the ID of the teacher (for ownership validation)
   * @return the list of questions with updated order
   */
  List<QuestionResponse> reorderQuestions(String quizId, ReorderQuestionsRequest request, String teacherId);

  /**
   * Batch create multiple questions in a quiz.
   *
   * @param quizId    the ID of the quiz
   * @param request   the batch create request with list of questions
   * @param teacherId the ID of the teacher (for ownership validation)
   * @return the list of created questions
   */
  List<QuestionResponse> batchCreateQuestions(String quizId, BatchCreateQuestionsRequest request, String teacherId);
}


