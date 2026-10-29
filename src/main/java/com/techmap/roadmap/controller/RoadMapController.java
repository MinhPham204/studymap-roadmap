package com.techmap.roadmap.controller;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.roadmap.dto.request.roadmap.*;
import com.techmap.roadmap.dto.request.roadmapresource.AddRoadmapResourceRequest;
import com.techmap.roadmap.dto.request.roadmapresource.RoadmapResourceResponse;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.dto.response.roadmap.CreateRoadMapResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapDetailResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapResponse;
import com.techmap.roadmap.dto.response.roadmap.UpdateImageResponse;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ECreationSource;
import com.techmap.roadmap.service.IRoadMapService;
import com.techmap.roadmap.service.impl.RoadmapDuplicationService;
import com.techmap.roadmap.config.aop.annotation.RequireEditAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("api/roadmap")
@Tag(name = "Roadmap controller")
public class RoadMapController {
        IRoadMapService roadmapService;
        RoadmapDuplicationService roadmapDuplicationService;

        /*
         * This controller is used for save new roadmap.
         */
        @Operation(summary = "Add roadmap", description = "This api is used for create new roadmap")
        @PreAuthorize("hasRole('TEACHER')")
        @PostMapping
        public ApiResponse<CreateRoadMapResponse> createRoadMap(
                        @Valid @RequestBody CreateRoadMapRequest roadmapRequest) {
                return ApiResponse.<CreateRoadMapResponse>builder().result(roadmapService.create(roadmapRequest))
                                .build();
        }

        @Operation(summary = "Duplicate roadmap", description = "Create a new private roadmap from the source Draft or current Published snapshot")
        @PreAuthorize("hasRole('TEACHER')")
        @RequireEditAccess(roadmapIdParam = "roadmapId")
        @PostMapping("/{roadmapId}/duplicate")
        public ApiResponse<CreateRoadMapResponse> duplicateRoadmap(
                        @PathVariable String roadmapId,
                        @Valid @RequestBody DuplicateRoadmapRequest request) {
                return ApiResponse.<CreateRoadMapResponse>builder()
                                .result(roadmapDuplicationService.duplicate(roadmapId, request,
                                                com.techmap.roadmap.utils.AuthenticationUtil.getUserIdFromToken()))
                                .build();
        }

        @Operation(summary = "Import AI-generated roadmap", description = "Create a roadmap with nodes and edges from AI output in one call")
        @PreAuthorize("hasRole('TEACHER') or hasRole('STUDENT')")
        @PostMapping("/ai-generated")
        public ApiResponse<CreateRoadMapResponse> createRoadMapFromAi(
                        @Valid @RequestBody AIGeneratedRoadmapImportRequest roadmapRequest) {
                return ApiResponse.<CreateRoadMapResponse>builder()
                                .result(roadmapService.createFromAiGenerated(roadmapRequest))
                                .build();
        }

        /*
         * This controller is used for get roadmap by id
         */
        @Operation(summary = "Get roadmap by id", description = "This api is used for get roadmap by id")
        @GetMapping("/{roadmapId}")
        public ApiResponse<RoadmapDetailResponse> getRoadMapById(@PathVariable("roadmapId") String id) {
                return ApiResponse.<RoadmapDetailResponse>builder()
                                .result(roadmapService.getRoadmapById(id))
                                .build();
        }

        /*
         * This controller is used for get roadmap belong to user
         */
        @Operation(summary = "Get my roadmap", description = "This api is used for get all roadmap by id")
        @GetMapping("/my-roadmap")
        public ApiResponse<PageResponse<RoadmapResponse>> getAllRoadMapOfUser(
                        @RequestParam(value = "page", required = false, defaultValue = "1") int page,
                        @RequestParam(value = "size", required = false, defaultValue = "10") int size,
                        @RequestParam(value = "search", required = false) String search,
                        @RequestParam(value = "creationSource", required = false) ECreationSource creationSource,
                        @RequestParam(value = "node", required = false, defaultValue = "true") boolean node,
                        @RequestParam(value = "edge", required = false, defaultValue = "true") boolean edge) {
                return ApiResponse.<PageResponse<RoadmapResponse>>builder()
                                .result(roadmapService.getMyRoadMap(page, size, search, creationSource, node,
                                                edge))
                                .build();
        }

        /*
         * This controller is used for get all roadmaps that user has permission to
         * access and view
         */
        @Operation(summary = "Get accessible roadmaps", description = "This api is used to get all roadmaps that user has permission to access and view (owned or shared)")
        @GetMapping("/accessible")
        public ApiResponse<PageResponse<RoadmapResponse>> getAccessibleRoadmaps(
                        @RequestParam(value = "page", required = false, defaultValue = "1") int page,
                        @RequestParam(value = "size", required = false, defaultValue = "10") int size,
                        @RequestParam(value = "search", required = false) String search) {
                return ApiResponse.<PageResponse<RoadmapResponse>>builder()
                                .result(roadmapService.getAccessibleRoadmaps(page, size, search))
                                .build();
        }

        @Operation(summary = "Get public community roadmaps", description = "This api is used to get all public roadmaps for community browsing")
        @GetMapping("/public")
        public ApiResponse<PageResponse<RoadmapResponse>> getPublicRoadmaps(
                        @RequestParam(value = "page", required = false, defaultValue = "1") int page,
                        @RequestParam(value = "size", required = false, defaultValue = "10") int size,
                        @RequestParam(value = "search", required = false) String search) {
                return ApiResponse.<PageResponse<RoadmapResponse>>builder()
                                .result(roadmapService.getPublicRoadmaps(page, size, search))
                                .build();
        }

        @Operation(summary = "Get public roadmap by id", description = "This api is used for public read-only roadmap detail")
        @GetMapping("/public/{roadmapId}")
        public ApiResponse<RoadmapDetailResponse> getPublicRoadMapById(@PathVariable("roadmapId") String id) {
                return ApiResponse.<RoadmapDetailResponse>builder()
                                .result(roadmapService.getPublicRoadmapById(id))
                                .build();
        }

        /*
         * This controller is used for soft delete a roadmap
         */
        @Operation(summary = "delete roadmap by id", description = "Only owner can delete roadmap")
        @PreAuthorize("hasRole('TEACHER')")
        @DeleteMapping("/{roadmapId}")
        public ApiResponse<Boolean> deleteRoadMap(@PathVariable("roadmapId") String id) {
                return ApiResponse.<Boolean>builder()
                                .message("Roadmap have been deleted")
                                .result(roadmapService.deleteRoadMap(id))
                                .build();
        }

        /*
         * This controller is used for update a node of roadmap
         * If node exist, only update this node
         * If node doesn't exist, add new node to roadmap
         */
        @Operation(summary = "Update a node by id", description = "Only the owner or group members with edit permission can update")
        @PatchMapping("/node/{roadmapId}")
        public ApiResponse<Boolean> updateNodesOfRoadmap(@PathVariable("roadmapId") String roadmapId,
                        @RequestBody NodeRequest nodeRequest) {
                return ApiResponse.<Boolean>builder()
                                .message("Node " + nodeRequest.getNodeId() + " have been updated")
                                .result(roadmapService.updateANodeOfRoadmap(roadmapId, nodeRequest))
                                .build();
        }

        /*
         * This controller is used for update a node of roadmap
         * If node exist, only update this node
         * If node doesn't exist, add new node to roadmap
         */
        @Operation(summary = "Update a node by id", description = "Only the owner or group members with edit permission can update")
        @PatchMapping("/node/status/{roadmapId}")
        public ApiResponse<Boolean> updateNodeStatusOfRoadmap(@PathVariable("roadmapId") String roadmapId,
                        @RequestBody NodeStatusRequest nodeStatusRequest) {
                return ApiResponse.<Boolean>builder()
                                .message("Node " + nodeStatusRequest.getNodeId() + " have been updated")
                                .result(roadmapService.updateStatusOfNode(roadmapId, nodeStatusRequest))
                                .build();
        }

        /*
         * This controller is used for update a edge of roadmap
         */
        @Operation(summary = "Update a edge by id", description = "Only the owner or group members with edit permission can update")
        @PatchMapping("/edge/{roadmapId}")
        public ApiResponse<Boolean> updateEdgesOfRoadmap(@PathVariable("roadmapId") String roadmapId,
                        @RequestBody EdgeRequest edgeRequest) {
                return ApiResponse.<Boolean>builder()
                                .message("Edge " + edgeRequest.getEdgeId() + " have been updated")
                                .result(roadmapService.updateAEdgeOfRoadmap(roadmapId, edgeRequest))
                                .build();
        }

        /*
         * This controller is used for update a edge of roadmap
         */
        @Operation(summary = "Update a edge by id", description = "Only the owner or group members with edit permission can update")
        @PatchMapping("/info/{roadmapId}")
        public ApiResponse<Boolean> updateInfoOfRoadmap(@PathVariable("roadmapId") String roadmapId,
                        @RequestBody RoadmapInfoRequest roadmapInfoRequest) {
                return ApiResponse.<Boolean>builder()
                                .result(roadmapService.updateInfomationOfRoadmap(roadmapId, roadmapInfoRequest))
                                .build();
        }

        @Operation(summary = "Publish or unpublish roadmap to community", description = "Only the owner can change roadmap scope between GROUP and PUBLIC")
        @PatchMapping("/{roadmapId}/scope")
        public ApiResponse<RoadmapResponse> updateRoadmapScope(
                        @PathVariable("roadmapId") String roadmapId,
                        @RequestParam("scope") EAccessStatusRoadmap scope) {
                return ApiResponse.<RoadmapResponse>builder()
                                .result(roadmapService.updateRoadmapScope(roadmapId, scope))
                                .build();
        }

        @PostMapping("/{roadmapId}/resources")
        @Operation(summary = "Add resource link to roadmap")
        public ApiResponse<RoadmapResourceResponse> addResource(
                        @PathVariable String roadmapId,
                        @Valid @RequestBody AddRoadmapResourceRequest request) {
                return ApiResponse.<RoadmapResourceResponse>builder()
                                .result(roadmapService.addResource(roadmapId, request))
                                .build();
        }

        @DeleteMapping("/{roadmapId}/resources/{resourceId}")
        @Operation(summary = "Remove resource link from roadmap")
        public ApiResponse<Void> removeResource(
                        @PathVariable String roadmapId,
                        @PathVariable String resourceId) {
                roadmapService.removeResource(roadmapId, resourceId);
                return ApiResponse.<Void>builder()
                                .message("Resource removed successfully")
                                .build();
        }

        @GetMapping("/{roadmapId}/resources")
        @Operation(summary = "List resource links for roadmap")
        public ApiResponse<List<RoadmapResourceResponse>> getResources(
                        @PathVariable String roadmapId) {
                return ApiResponse.<List<RoadmapResourceResponse>>builder()
                                .result(roadmapService.getResources(roadmapId))
                                .build();
        }

        @Operation(summary = "Update image of roadmap")
        @PatchMapping("/image/{roadmapId}")
        public ApiResponse<UpdateImageResponse> updateImageOfRoadmap(
                        @PathVariable String roadmapId,
                        @Valid @RequestBody UpdateRoadmapImageRequest request) {
                return ApiResponse.<UpdateImageResponse>builder()
                                .result(roadmapService.updateImageOfRoadmap(roadmapId, request))
                                .message("Update roadmap image successfully")
                                .build();
        }

        /*
         * This controller is used for get roadmap by userId
         */
        @Operation(summary = "Get my roadmap", description = "This api is used for get all roadmap by user id")
        @GetMapping("/{userId}/roadmaps")
        @PreAuthorize("hasRole('ADMIN')")
        public ApiResponse<PageResponse<RoadmapResponse>> getRoadmapByUserId(
                @PathVariable String userId,
                @RequestParam(value = "page", required = false, defaultValue = "1") int page,
                @RequestParam(value = "size", required = false, defaultValue = "10") int size,
                @RequestParam(value = "search", required = false) String search,
                @RequestParam(value = "creationSource", required = false) ECreationSource creationSource,
                @RequestParam(value = "node", required = false, defaultValue = "false") boolean node,
                @RequestParam(value = "edge", required = false, defaultValue = "false") boolean edge) {
                return ApiResponse.<PageResponse<RoadmapResponse>>builder()
                        .result(roadmapService.getRoadmapByUserId(userId, page, size, search, creationSource, node,
                                edge))
                        .build();
        }
}
