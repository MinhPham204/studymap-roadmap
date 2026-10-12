package com.techmap.roadmap.controller;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.roadmap.dto.request.roadmap.NodeTrackingUpdateRequest;
import com.techmap.roadmap.dto.response.roadmap.NodeTrackingResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapTrackingProgressResponse;
import com.techmap.roadmap.service.INodeProgressTrackingService;
import com.techmap.shared.utils.AuthenticationUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("api/roadmap-tracking-progress")
@Tag(name = "Roadmap Tracking Progress Controller")
public class RoadmapProgressTrackingController {

        INodeProgressTrackingService trackingService;

        /*
         * Lấy toàn bộ progress của user thuộc roadmap
         */
        @Operation(summary = "Get tracking of roadmap", description = "Return all node tracking status for current user")
        @GetMapping("/{roadmapId}")
        public ApiResponse<RoadmapTrackingProgressResponse> getTracking(@PathVariable String roadmapId) {

                String userId = AuthenticationUtil.getUserIdFromToken();

                return ApiResponse.<RoadmapTrackingProgressResponse>builder()
                                .result(trackingService.getTracking(roadmapId, userId))
                                .build();
        }

        @Operation(summary = "Get tracking of roadmap", description = "Return all node tracking status for current user")
        @GetMapping("/{roadmapId}/{nodeId}")
        public ApiResponse<NodeTrackingResponse> getStausOfANode(@PathVariable String roadmapId,
                        @PathVariable String nodeId) {

                String userId = AuthenticationUtil.getUserIdFromToken();

                return ApiResponse.<NodeTrackingResponse>builder()
                                .result(trackingService.getStatusOfANode(roadmapId, userId, nodeId))
                                .build();
        }

        /*
         * Update trạng thái của 1 node (PENDING → IN_PROGRESS → DONE...)
         */
        @Operation(summary = "Update tracking of a node", description = "Update status of a node in roadmap for current user")
        @PatchMapping("/{roadmapId}")
        public ApiResponse<Boolean> updateNodeTracking(
                        @PathVariable String roadmapId,
                        @RequestBody NodeTrackingUpdateRequest request) {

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
        public ApiResponse<Boolean> resetProgress(@PathVariable String roadmapId) {

                String userId = AuthenticationUtil.getUserIdFromToken();

                return ApiResponse.<Boolean>builder()
                                .message("Progress has been reset")
                                .result(trackingService.resetTracking(roadmapId, userId))
                                .build();
        }

        /*
         * Mark toàn bộ node = DONE
         */
        @Operation(summary = "Mark all done", description = "Set all node status to DONE for current user")
        @PostMapping("/done/{roadmapId}")
        public ApiResponse<Boolean> markAllDone(@PathVariable String roadmapId) {

                String userId = AuthenticationUtil.getUserIdFromToken();

                return ApiResponse.<Boolean>builder()
                                .message("All nodes marked as DONE")
                                .result(trackingService.markAllDone(roadmapId, userId))
                                .build();
        }
}
