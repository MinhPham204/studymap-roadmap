package com.techmap.learning.controller;

import com.techmap.learning.dto.request.assignment.SubmitAssignmentRequest;
import com.techmap.learning.dto.response.assignment.AssignmentResponse;
import com.techmap.learning.dto.response.assignment.AssignmentSubmissionResponse;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.IAssignmentSubmissionService;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.shared.dto.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("api/assignment")
@Tag(name = "Student assignment controller")
@PreAuthorize("hasAnyRole('STUDENT', 'TEACHER')")
public class StudentAssignmentController {

  IAssignmentService assignmentService;
  IAssignmentSubmissionService assignmentSubmissionService;

  @Operation(summary = "Get student assignment workspace")
  @GetMapping("/workspace")
  public ApiResponse<PageResponse<AssignmentResponse>> getWorkspace(
      @org.springframework.web.bind.annotation.RequestParam(value = "roadmapId", required = false) String roadmapId,
      @org.springframework.web.bind.annotation.RequestParam(value = "allocationId", required = false) String allocationId,
      @org.springframework.web.bind.annotation.RequestParam(value = "roadmapVersionId", required = false) String roadmapVersionId,
      @org.springframework.web.bind.annotation.RequestParam(value = "page", defaultValue = "1") int page,
      @org.springframework.web.bind.annotation.RequestParam(value = "size", defaultValue = "20") int size) {
    return ApiResponse.<PageResponse<AssignmentResponse>>builder()
        .result(assignmentService.getStudentWorkspace(roadmapId, page, size, allocationId, roadmapVersionId))
        .build();
  }

  @Operation(summary = "Submit assignment")
  @PostMapping("/{id}/submit")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<AssignmentSubmissionResponse> submit(
      @PathVariable String id,
      @Valid @RequestBody SubmitAssignmentRequest request) {
    return ApiResponse.<AssignmentSubmissionResponse>builder()
        .result(assignmentSubmissionService.submit(id, request))
        .message("Assignment submitted successfully")
        .build();
  }

  @Operation(summary = "Get my assignment submission")
  @GetMapping("/{id}/my-submission")
  public ApiResponse<AssignmentSubmissionResponse> getMySubmission(@PathVariable String id,
      @org.springframework.web.bind.annotation.RequestParam(value = "allocationId", required = false) String allocationId,
      @org.springframework.web.bind.annotation.RequestParam(value = "logicalActivityId", required = false) String logicalActivityId) {
    return ApiResponse.<AssignmentSubmissionResponse>builder()
        .result(assignmentSubmissionService.getMySubmission(id, allocationId, logicalActivityId))
        .build();
  }
}
