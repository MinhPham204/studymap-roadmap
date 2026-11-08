package com.techmap.learning.controller;

import com.techmap.learning.dto.ApiResponse;
import com.techmap.learning.dto.request.CreateQuestionRequest;
import com.techmap.learning.dto.request.ReorderQuestionsRequest;
import com.techmap.learning.dto.request.SaveQuizContentRequest;
import com.techmap.learning.dto.request.UpdateQuestionRequest;
import com.techmap.learning.dto.response.QuestionResponse;
import com.techmap.learning.dto.response.QuizContentResponse;
import com.techmap.learning.service.QuestionService;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.http.HttpStatus;
import com.techmap.shared.utils.AuthenticationUtil;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller for Question management operations within quizzes.
 * All endpoints require TEACHER role.
 */
@RestController
@RequestMapping({"/api/v1/quizzes/{quizId}/questions", "/learning/api/v1/quizzes/{quizId}/questions"})
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@PreAuthorize("hasRole('TEACHER')")
public class QuestionController {

  QuestionService questionService;

  @PutMapping("/content")
  public ApiResponse<QuizContentResponse> saveQuizContent(
      @PathVariable String quizId,
      @Valid @RequestBody SaveQuizContentRequest request) {
    QuizContentResponse response = questionService.saveQuizContent(
        quizId, request, AuthenticationUtil.getUserIdFromToken());
    return ApiResponse.<QuizContentResponse>builder()
        .code(1000)
        .message("Quiz content saved successfully")
        .result(response)
        .build();
  }

  /**
   * Create a new question in a quiz.
   *
   * @param quizId  the quiz ID
   * @param request the question creation request
   * @param jwt     the authenticated user's JWT token
   * @return the created question
   */
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<QuestionResponse> createQuestion(
      @PathVariable String quizId,
      @Valid @RequestBody CreateQuestionRequest request) {
    String teacherId = AuthenticationUtil.getUserIdFromToken();
    QuestionResponse response = questionService.createQuestion(quizId, request, teacherId);
    return ApiResponse.<QuestionResponse>builder()
        .code(1000)
        .message("Question created successfully")
        .result(response)
        .build();
  }

  /**
   * Get a question by ID.
   *
   * @param quizId     the quiz ID
   * @param questionId the question ID
   * @param jwt        the authenticated user's JWT token
   * @return the question details
   */
  @GetMapping("/{questionId}")
  public ApiResponse<QuestionResponse> getQuestionById(
      @PathVariable String quizId,
      @PathVariable String questionId) {
    String teacherId = AuthenticationUtil.getUserIdFromToken();
    QuestionResponse response = questionService.getQuestionById(quizId, questionId, teacherId);
    return ApiResponse.<QuestionResponse>builder()
        .code(1000)
        .message("Question retrieved successfully")
        .result(response)
        .build();
  }

  /**
   * Update a question.
   *
   * @param quizId     the quiz ID
   * @param questionId the question ID
   * @param request    the update request
   * @param jwt        the authenticated user's JWT token
   * @return the updated question
   */
  @PutMapping("/{questionId}")
  public ApiResponse<QuestionResponse> updateQuestion(
      @PathVariable String quizId,
      @PathVariable String questionId,
      @Valid @RequestBody UpdateQuestionRequest request) {
    String teacherId = AuthenticationUtil.getUserIdFromToken();
    QuestionResponse response = questionService.updateQuestion(quizId, questionId, request, teacherId);
    return ApiResponse.<QuestionResponse>builder()
        .code(1000)
        .message("Question updated successfully")
        .result(response)
        .build();
  }

  /**
   * Delete a question from a quiz.
   *
   * @param quizId     the quiz ID
   * @param questionId the question ID
   * @param jwt        the authenticated user's JWT token
   */
  @DeleteMapping("/{questionId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteQuestion(
      @PathVariable String quizId,
      @PathVariable String questionId) {
    String teacherId = AuthenticationUtil.getUserIdFromToken();
    questionService.deleteQuestion(quizId, questionId, teacherId);
  }

  /**
   * Reorder questions within a quiz.
   *
   * @param quizId  the quiz ID
   * @param request the reorder request with ordered question IDs
   * @param jwt     the authenticated user's JWT token
   * @return the list of questions with updated order
   */
  @PutMapping("/reorder")
  public ApiResponse<List<QuestionResponse>> reorderQuestions(
      @PathVariable String quizId,
      @Valid @RequestBody ReorderQuestionsRequest request) {
    String teacherId = AuthenticationUtil.getUserIdFromToken();
    List<QuestionResponse> response = questionService.reorderQuestions(quizId, request, teacherId);
    return ApiResponse.<List<QuestionResponse>>builder()
        .code(1000)
        .message("Questions reordered successfully")
        .result(response)
        .build();
  }
}


