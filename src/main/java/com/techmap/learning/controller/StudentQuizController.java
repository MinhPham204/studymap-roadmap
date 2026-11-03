package com.techmap.learning.controller;

import com.techmap.learning.dto.ApiResponse;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.dto.response.QuizListResponse;
import com.techmap.learning.service.QuizService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import com.techmap.shared.utils.AuthenticationUtil;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

/**
 * REST controller for student-facing quiz endpoints.
 * All endpoints require STUDENT role.
 */
@RestController
@RequestMapping({"/api/v1/quizzes", "/learning/api/v1/quizzes"})
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@PreAuthorize("hasRole('STUDENT')")
public class StudentQuizController {

  QuizService quizService;

  /**
   * Get available quizzes for the authenticated student.
   * Returns quizzes linked to roadmaps the student has access to,
   * filtered by visible=true and deleted=false.
   *
   * @param page the page number (0-based, default 0)
   * @param size the page size (default 10)
   * @param sort the sort field and direction (default "title,asc")
   * @param jwt  the authenticated user's JWT token
   * @return paginated list of available quizzes
   */
  @GetMapping("/available")
  public ApiResponse<QuizListResponse> getAvailableQuizzes(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "10") int size,
      @RequestParam(defaultValue = "title,asc") String sort,
      @RequestParam(required = false) String roadmapId,
      @RequestParam(required = false) String nodeId,
      @RequestParam(required = false) String allocationId) {

    String studentId = AuthenticationUtil.getUserIdFromToken();

    // Parse sort parameter
    String[] sortParts = sort.split(",");
    String sortField = sortParts[0];
    Sort.Direction direction = sortParts.length > 1 && sortParts[1].equalsIgnoreCase("desc")
        ? Sort.Direction.DESC
        : Sort.Direction.ASC;

    Pageable pageable = PageRequest.of(page, size, Sort.by(direction, sortField));

    QuizListResponse response = quizService.getAvailableQuizzes(studentId, roadmapId, nodeId, allocationId, pageable);
    return ApiResponse.<QuizListResponse>builder()
        .code(1000)
        .message("Available quizzes retrieved successfully")
        .result(response)
        .build();
  }

  @GetMapping("/by-node/{nodeId}")
  public ApiResponse<List<QuizDetailResponse>> getQuizzesByNode(
      @PathVariable String nodeId,
      @RequestParam(required = false) String roadmapId,
      @RequestParam(required = false) String allocationId,
      @RequestParam(required = false) String roadmapVersionId) {
    String studentId = AuthenticationUtil.getUserIdFromToken();
    List<QuizDetailResponse> result = quizService.getVisibleQuizzesByNode(
        nodeId, studentId, roadmapId, allocationId, roadmapVersionId);
    return ApiResponse.<List<QuizDetailResponse>>builder()
        .code(1000)
        .message("Node quizzes retrieved successfully")
        .result(result)
        .build();
  }
}

