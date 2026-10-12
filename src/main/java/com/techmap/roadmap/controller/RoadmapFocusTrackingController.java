package com.techmap.roadmap.controller;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.roadmap.config.aop.annotation.CheckRoadmapAccess;
import com.techmap.roadmap.dto.request.roadmap.CreateFocusSessionRequest;
import com.techmap.roadmap.dto.request.roadmap.UpdateFocusedMinutesRequest;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.dto.response.roadmap.FocusSessionStatisticsResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapFocusTrackingResponse;
import com.techmap.roadmap.service.IRoadmapFocusTrackingService;
import com.techmap.shared.utils.AuthenticationUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.annotation.ResponseStatus;

@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("api/roadmap")
@Tag(name = "Roadmap focus tracking controller")
public class RoadmapFocusTrackingController {

  IRoadmapFocusTrackingService roadmapFocusTrackingService;

  @Operation(summary = "Create focus session", description = "Create one focus session record for current user on a roadmap")
  @PostMapping("/{roadmapId}/focus-tracking/sessions")
  @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<RoadmapFocusTrackingResponse> createFocusSession(
      @PathVariable String roadmapId,
      @Valid @RequestBody CreateFocusSessionRequest request) {
    String userId = AuthenticationUtil.getUserIdFromToken();
    return ApiResponse.<RoadmapFocusTrackingResponse>builder()
        .message("Focus session created")
        .result(roadmapFocusTrackingService.createFocusSession(roadmapId, userId, request))
        .build();
  }

  @Operation(summary = "Update focused minutes", description = "Update focused minutes for one focus session by session id")
  @PatchMapping("/focus-tracking/sessions/{sessionId}")
  public ApiResponse<RoadmapFocusTrackingResponse> updateFocusedMinutes(
      @PathVariable String sessionId,
      @Valid @RequestBody UpdateFocusedMinutesRequest request) {
    String userId = AuthenticationUtil.getUserIdFromToken();
    return ApiResponse.<RoadmapFocusTrackingResponse>builder()
        .message("Focused minutes updated")
        .result(roadmapFocusTrackingService.updateFocusedMinutes(sessionId, userId, request))
        .build();
  }

  @Operation(summary = "Get my focus sessions", description = "Get paginated focus sessions of current user across all roadmaps")
  @GetMapping("/focus-tracking/sessions")
  public ApiResponse<PageResponse<RoadmapFocusTrackingResponse>> getFocusSessions(
      @RequestParam(value = "page", required = false, defaultValue = "1") int page,
      @RequestParam(value = "size", required = false, defaultValue = "10") int size) {
    String userId = AuthenticationUtil.getUserIdFromToken();
    return ApiResponse.<PageResponse<RoadmapFocusTrackingResponse>>builder()
        .result(roadmapFocusTrackingService.getFocusSessions(userId, page, size))
        .build();
  }

  @Operation(summary = "Get my focus statistics", description = "Get statistical numbers for current user's focus sessions")
  @GetMapping("/focus-tracking/statistics")
  public ApiResponse<FocusSessionStatisticsResponse> getFocusSessionStatistics() {
    String userId = AuthenticationUtil.getUserIdFromToken();
    return ApiResponse.<FocusSessionStatisticsResponse>builder()
        .result(roadmapFocusTrackingService.getFocusSessionStatistics(userId))
        .build();
  }
}
