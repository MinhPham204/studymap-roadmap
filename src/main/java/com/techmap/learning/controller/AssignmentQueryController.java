package com.techmap.learning.controller;

import com.techmap.learning.dto.response.assignment.AssignmentResponse;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.roadmap.config.aop.annotation.CheckRoadmapAccess;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("api")
@Tag(name = "Assignment query controller")
@PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
public class AssignmentQueryController {

  IAssignmentService assignmentService;

  @Operation(summary = "List roadmap assignments")
  @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
  @GetMapping("/roadmap/{roadmapId}/assignments")
  public ApiResponse<PageResponse<AssignmentResponse>> getAssignmentsByRoadmap(
      @PathVariable String roadmapId,
      @RequestParam(value = "page", defaultValue = "1") int page,
      @RequestParam(value = "size", defaultValue = "10") int size) {
    boolean visibleOnly = !AuthenticationUtil.hasRole("TEACHER");
    return ApiResponse.<PageResponse<AssignmentResponse>>builder()
        .result(assignmentService.getAssignmentsByRoadmap(roadmapId, page, size, visibleOnly))
        .build();
  }

  @Operation(summary = "Get assignment detail")
  @GetMapping("/assignment/{id}")
  public ApiResponse<AssignmentResponse> getAssignment(@PathVariable String id) {
    return ApiResponse.<AssignmentResponse>builder()
        .result(assignmentService.getAssignment(id))
        .build();
  }
}
