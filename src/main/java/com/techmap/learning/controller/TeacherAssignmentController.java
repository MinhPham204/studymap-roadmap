package com.techmap.learning.controller;

import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.dto.request.DuplicateContentRequest;
import com.techmap.learning.dto.request.assignment.GradeSubmissionRequest;
import com.techmap.learning.dto.request.assignment.UpdateAssignmentFileUrlRequest;
import com.techmap.learning.dto.request.assignment.UpdateAssignmentRequest;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("api")
@Tag(name = "Teacher assignment controller")
@PreAuthorize("hasRole('TEACHER')")
public class TeacherAssignmentController {

  IAssignmentService assignmentService;
  IAssignmentSubmissionService assignmentSubmissionService;

  @Operation(summary = "Create assignment")
  @PostMapping("/roadmap/{roadmapId}/assignments")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<AssignmentResponse> createAssignment(
      @PathVariable String roadmapId,
      @Valid @RequestBody CreateAssignmentRequest request) {
    return ApiResponse.<AssignmentResponse>builder()
        .result(assignmentService.createAssignment(roadmapId, request))
        .message("Assignment created successfully")
        .build();
  }

  @Operation(summary = "Copy assignment into a new reusable draft asset")
  @PostMapping("/assignment/{id}/duplicate")
  public ApiResponse<AssignmentResponse> duplicateAssignment(@PathVariable String id,
      @Valid @RequestBody DuplicateContentRequest request) {
    return ApiResponse.<AssignmentResponse>builder().result(assignmentService.duplicateAssignment(id, request))
        .message("Assignment copied to a new draft asset").build();
  }

  @Operation(summary = "Update assignment metadata")
  @PutMapping("/assignment/{id}")
  public ApiResponse<AssignmentResponse> updateAssignment(
      @PathVariable String id,
      @Valid @RequestBody UpdateAssignmentRequest request) {
    return ApiResponse.<AssignmentResponse>builder()
        .result(assignmentService.updateAssignment(id, request))
        .message("Assignment updated successfully")
        .build();
  }

  @Operation(summary = "Update assignment file URL")
  @PatchMapping("/assignment/{id}/file-url")
  public ApiResponse<AssignmentResponse> updateFileUrl(
      @PathVariable String id,
      @Valid @RequestBody UpdateAssignmentFileUrlRequest request) {
    return ApiResponse.<AssignmentResponse>builder()
        .result(assignmentService.updateFileUrl(id, request))
        .message("Assignment file URL updated successfully")
        .build();
  }

  @Operation(summary = "Delete assignment")
  @DeleteMapping("/assignment/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteAssignment(@PathVariable String id) {
    assignmentService.deleteAssignment(id);
  }

  @Operation(summary = "Get my assignments")
  @GetMapping("/assignment/my-assignments")
  public ApiResponse<PageResponse<AssignmentResponse>> getMyAssignments(
      @RequestParam(value = "roadmapId", required = false) String roadmapId,
      @RequestParam(value = "allocationId", required = false) String allocationId,
      @RequestParam(value = "page", defaultValue = "1") int page,
      @RequestParam(value = "size", defaultValue = "10") int size) {
    return ApiResponse.<PageResponse<AssignmentResponse>>builder()
        .result(assignmentService.getMyAssignments(roadmapId, page, size, allocationId))
        .build();
  }

  @Operation(summary = "Get submissions for assignment")
  @GetMapping("/assignment/{id}/submissions")
  public ApiResponse<PageResponse<AssignmentSubmissionResponse>> getSubmissions(
      @PathVariable String id,
      @RequestParam(value = "page", defaultValue = "1") int page,
      @RequestParam(value = "size", defaultValue = "10") int size,
      @RequestParam(required = false) String allocationId, @RequestParam(required = false) String logicalActivityId) {
    return ApiResponse.<PageResponse<AssignmentSubmissionResponse>>builder()
        .result(assignmentSubmissionService.getSubmissions(id, page, size, allocationId, logicalActivityId))
        .build();
  }

  @Operation(summary = "Grade assignment submission")
  @PatchMapping("/assignment/{id}/submissions/{subId}/grade")
  public ApiResponse<AssignmentSubmissionResponse> gradeSubmission(
      @PathVariable String id,
      @PathVariable String subId,
      @Valid @RequestBody GradeSubmissionRequest request) {
    return ApiResponse.<AssignmentSubmissionResponse>builder()
        .result(assignmentSubmissionService.gradeSubmission(id, subId, request))
        .message("Submission graded successfully")
        .build();
  }
}

