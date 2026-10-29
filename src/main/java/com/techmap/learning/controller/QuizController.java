package com.techmap.learning.controller;

import com.techmap.learning.dto.ApiResponse;
import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.DuplicateContentRequest;
import com.techmap.learning.dto.request.QuizFilterParams;
import com.techmap.learning.dto.request.ToggleVisibilityRequest;
import com.techmap.learning.dto.request.UpdateQuizRequest;
import com.techmap.learning.dto.response.QuestionResponse;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.dto.response.QuizListResponse;
import com.techmap.learning.service.QuestionService;
import com.techmap.learning.service.QuizService;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for Quiz management operations.
 * All endpoints require TEACHER role.
 */
@RestController
@RequestMapping({"/api/v1/quizzes", "/learning/api/v1/quizzes"})
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@PreAuthorize("hasRole('TEACHER')")
public class QuizController {

        QuizService quizService;
        QuestionService questionService;

        /**
         * Create a new quiz.
         *
         * @param request the quiz creation request
         * @param jwt     the authenticated user's JWT token
         * @return the created quiz details
         */
        @PostMapping
        public ApiResponse<QuizDetailResponse> createQuiz(
                        @Valid @RequestBody CreateQuizRequest request) {
                String teacherId = AuthenticationUtil.getUserIdFromToken();
                QuizDetailResponse response = quizService.createQuiz(request, teacherId);
                return ApiResponse.<QuizDetailResponse>builder()
                                .code(1000)
                                .message("Quiz created successfully")
                                .result(response)
                                .build();
        }

        @PostMapping("/{quizId}/duplicate")
        public ApiResponse<QuizDetailResponse> duplicateQuiz(@PathVariable String quizId,
                        @Valid @RequestBody DuplicateContentRequest request) {
                return ApiResponse.<QuizDetailResponse>builder().code(1000)
                                .message("Quiz copied to a new draft asset")
                                .result(quizService.duplicateQuiz(quizId, request,
                                                AuthenticationUtil.getUserIdFromToken())).build();
        }

        /**
         * Toggle quiz visibility (hide/unhide).
         *
         * @param quizId  the quiz ID
         * @param request the visibility toggle request
         * @param jwt     the authenticated user's JWT token
         * @return the updated quiz details
         */
        @PutMapping("/{quizId}/visibility")
        public ApiResponse<QuizDetailResponse> toggleVisibility(
                        @PathVariable String quizId,
                        @Valid @RequestBody ToggleVisibilityRequest request) {
                String teacherId = AuthenticationUtil.getUserIdFromToken();
                QuizDetailResponse response = quizService.toggleVisibility(quizId, request.getVisible(), teacherId);
                return ApiResponse.<QuizDetailResponse>builder()
                                .code(1000)
                                .message("Quiz visibility updated")
                                .result(response)
                                .build();
        }

        /**
         * Delete a quiz. Only draft quizzes (not visible) can be deleted.
         *
         * @param quizId the quiz ID
         * @param jwt    the authenticated user's JWT token
         */
        @DeleteMapping("/{quizId}")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        public void deleteQuiz(
                        @PathVariable String quizId) {
                String teacherId = AuthenticationUtil.getUserIdFromToken();
                quizService.deleteQuiz(quizId, teacherId);
        }

        /**
         * Get quiz by ID with details.
         *
         * @param quizId the quiz ID
         * @param jwt    the authenticated user's JWT token
         * @return the quiz details
         */
        @GetMapping("/{quizId}")
        public ApiResponse<QuizDetailResponse> getQuizById(
                        @PathVariable String quizId) {
                String teacherId = AuthenticationUtil.getUserIdFromToken();
                QuizDetailResponse response = quizService.getQuizById(quizId, teacherId);
                return ApiResponse.<QuizDetailResponse>builder()
                                .code(1000)
                                .message("Quiz retrieved successfully")
                                .result(response)
                                .build();
        }

        /**
         * Get all questions for a quiz.
         *
         * @param quizId the quiz ID
         * @param jwt    the authenticated user's JWT token
         * @return list of questions ordered by orderIndex
         */
        @GetMapping("/{quizId}/questions")
        public ApiResponse<java.util.List<QuestionResponse>> getQuestionsByQuizId(
                        @PathVariable String quizId) {
                String teacherId = AuthenticationUtil.getUserIdFromToken();
                java.util.List<QuestionResponse> response = questionService.getQuestionsByQuizId(quizId, teacherId);
                return ApiResponse.<java.util.List<QuestionResponse>>builder()
                                .code(1000)
                                .message("Questions retrieved successfully")
                                .result(response)
                                .build();
        }

        /**
         * Get teacher's quizzes with optional filtering and pagination.
         *
         * @param roadmapId filter by roadmap ID (optional)
         * @param visible   filter by visibility status (optional)
         * @param search    search by quiz title (optional)
         * @param page      page number (default: 0)
         * @param size      page size (default: 10)
         * @param sortBy    sort field (default: createdAt)
         * @param sortDir   sort direction (default: desc)
         * @param jwt       the authenticated user's JWT token
         * @return paginated list of quizzes
         */
        @GetMapping("/my-quizzes")
        public ApiResponse<QuizListResponse> getMyQuizzes(
                        @RequestParam(required = false) String roadmapId,
                        @RequestParam(required = false) String nodeId,
                        @RequestParam(required = false) Boolean visible,
                        @RequestParam(required = false) String search,
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "10") int size,
                        @RequestParam(defaultValue = "createdAt") String sortBy,
                        @RequestParam(defaultValue = "desc") String sortDir) {
                String teacherId = AuthenticationUtil.getUserIdFromToken();

                QuizFilterParams params = QuizFilterParams.builder()
                                .roadmapId(roadmapId)
                                .nodeId(nodeId)
                                .visible(visible)
                                .search(search)
                                .build();

                Sort sort = sortDir.equalsIgnoreCase("asc")
                                ? Sort.by(sortBy).ascending()
                                : Sort.by(sortBy).descending();
                Pageable pageable = PageRequest.of(page, size, sort);

                QuizListResponse response = quizService.getMyQuizzes(teacherId, params, pageable);
                return ApiResponse.<QuizListResponse>builder()
                                .code(1000)
                                .message("Quizzes retrieved successfully")
                                .result(response)
                                .build();
        }

        /**
         * Update quiz details. Quiz must be in DRAFT status.
         *
         * @param quizId  the quiz ID
         * @param request the update request
         * @param jwt     the authenticated user's JWT token
         * @return the updated quiz details
         */
        @PutMapping("/{quizId}")
        public ApiResponse<QuizDetailResponse> updateQuiz(
                        @PathVariable String quizId,
                        @Valid @RequestBody UpdateQuizRequest request) {
                String teacherId = AuthenticationUtil.getUserIdFromToken();
                QuizDetailResponse response = quizService.updateQuiz(quizId, request, teacherId);
                return ApiResponse.<QuizDetailResponse>builder()
                                .code(1000)
                                .message("Quiz updated successfully")
                                .result(response)
                                .build();
        }
}


