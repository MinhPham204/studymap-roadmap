package com.techmap.roadmap.controller;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.roadmap.dto.request.roadmap.NodeTrackingUpdateRequest;
import com.techmap.roadmap.dto.response.roadmap.NodeTrackingResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapTrackingProgressResponse;
import com.techmap.roadmap.service.INodeProgressTrackingService;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassRoadmapAllocationDtos.LearningProgressResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;

@Slf4j
@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("api/roadmap-tracking-progress")
@Tag(name = "Roadmap Tracking Progress Controller")
@PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
public class RoadmapProgressTrackingController {

        INodeProgressTrackingService trackingService;
        ClassRoadmapAllocationService allocations;

        @Operation(summary = "Get batch learner outline progress", description = "Returns current Published item and node progress in personal or authorized allocation scope")
        @GetMapping("/{roadmapId}/learning-progress")
        @PreAuthorize("hasRole('STUDENT')")
        public ApiResponse<LearningProgressResponse> getLearningProgress(@PathVariable String roadmapId,
                        @RequestParam(required = false) String allocationId) {
                return ApiResponse.<LearningProgressResponse>builder()
                                .result(allocations.learningProgressForRoadmap(roadmapId, allocationId, AuthenticationUtil.getUserIdFromToken()))
                                .build();
        }

        /*
         * Lấy toàn bộ progress của user thuộc roadmap
         */
        @Operation(summary = "Get tracking of roadmap", description = "Return all node tracking status for current user")
        @GetMapping("/{roadmapId}")
        public ApiResponse<RoadmapTrackingProgressResponse> getTracking(@PathVariable String roadmapId,
                        @RequestParam(required = false) String allocationId,
                        @RequestParam(required = false) String roadmapVersionId) {

                String userId = AuthenticationUtil.getUserIdFromToken();

                return ApiResponse.<RoadmapTrackingProgressResponse>builder()
                                .result(roadmapVersionId == null || roadmapVersionId.isBlank()
                                        ? trackingService.getTracking(roadmapId, userId, allocationId)
                                        : trackingService.getTrackingVersion(roadmapId, userId, allocationId, roadmapVersionId))
                                .build();
        }

        @Operation(summary = "Get tracking of roadmap", description = "Return all node tracking status for current user")
        @GetMapping("/{roadmapId}/{nodeId}")
        public ApiResponse<NodeTrackingResponse> getStausOfANode(@PathVariable String roadmapId,
                        @PathVariable String nodeId,
                        @RequestParam(required = false) String allocationId) {

                String userId = AuthenticationUtil.getUserIdFromToken();

                return ApiResponse.<NodeTrackingResponse>builder()
                                .result(trackingService.getStatusOfANode(roadmapId, userId, nodeId, allocationId))
                                .build();
        }

        /*
         * Update trạng thái của 1 node (PENDING → IN_PROGRESS → DONE...)
         */
        @Operation(summary = "Update tracking of a node", description = "Update status of a node in roadmap for current user")
        @PatchMapping("/{roadmapId}")
        public ApiResponse<Boolean> updateNodeTracking(
                        @PathVariable String roadmapId,
                        @Valid @RequestBody NodeTrackingUpdateRequest request) {

                String userId = AuthenticationUtil.getUserIdFromToken();

                return ApiResponse.<Boolean>builder()
                                .message("Tracking status updated")
                                .result(trackingService.updateTracking(roadmapId, userId, request))
                                .build();
        }

        /*
         * Reset toàn bộ progress của user → tất cả PENDING
         */
        @Operation(summary = "Reset progress", description = "Set all node status to PENDING for current user")
        @PostMapping("/reset/{roadmapId}")
        public ApiResponse<Boolean> resetProgress(@PathVariable String roadmapId,
                        @RequestParam(required = false) String allocationId) {

                String userId = AuthenticationUtil.getUserIdFromToken();

                return ApiResponse.<Boolean>builder()
                                .message("Progress has been reset")
                                .result(trackingService.resetTracking(roadmapId, userId, allocationId))
                                .build();
        }

        /*
         * Mark toàn bộ node = DONE
         */
        @Operation(summary = "Retired bulk completion", description = "Always returns HTTP 410; completion requires learning evidence", deprecated = true)
        @PostMapping("/done/{roadmapId}")
        public ApiResponse<Boolean> markAllDone(@PathVariable String roadmapId) {

                throw new AppException(ErrorCode.BULK_COMPLETION_RETIRED);
        }
}
