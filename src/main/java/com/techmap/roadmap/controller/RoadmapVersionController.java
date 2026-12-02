package com.techmap.roadmap.controller;

import com.techmap.roadmap.config.aop.annotation.CheckRoadmapAccess;
import com.techmap.roadmap.config.aop.annotation.CheckRoadmapOwner;
import com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest;
import com.techmap.roadmap.dto.response.roadmap.RoadmapVersionResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.roadmap.utils.AuthenticationUtil;
import com.techmap.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("api/roadmap/{roadmapId}")
public class RoadmapVersionController {
    private final RoadmapVersionService versionService;

    @PostMapping("/publish")
    @PreAuthorize("hasRole('TEACHER')")
    @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
    public ApiResponse<RoadmapPublishedResponse> publish(
            @PathVariable String roadmapId,
            @Valid @RequestBody PublishRoadmapRequest request) {
        return ApiResponse.<RoadmapPublishedResponse>builder()
                .result(versionService.publishCurrent(roadmapId, request.publishRequestId(),
                        AuthenticationUtil.getUserIdFromToken(), request.attachmentConflictResolutions(), request.placementResolutions()))
                .build();
    }

    @GetMapping("/publish-placement-impacts")
    @PreAuthorize("hasRole('TEACHER')")
    @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
    public ApiResponse<List<com.techmap.roadmap.dto.response.roadmap.PlacementImpactResponse>> getPlacementImpacts(
            @PathVariable String roadmapId) {
        return ApiResponse.<List<com.techmap.roadmap.dto.response.roadmap.PlacementImpactResponse>>builder()
                .result(versionService.previewPlacementImpacts(roadmapId)).build();
    }

    @PatchMapping("/published/attachments/{logicalActivityId}")
    @PreAuthorize("hasRole('TEACHER')")
    @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
    public ApiResponse<RoadmapPublishedResponse> replacePublishedActivity(
            @PathVariable String roadmapId, @PathVariable String logicalActivityId,
            @Valid @RequestBody com.techmap.roadmap.dto.request.roadmap.ReplacePublishedActivityRequest request) {
        var withPathIdentity = new com.techmap.roadmap.dto.request.roadmap.ReplacePublishedActivityRequest(
                request.requestId(), request.expectedPublishEventId(), logicalActivityId,
                request.expectedAssetId(), request.assetType(), request.newAssetId());
        return ApiResponse.<RoadmapPublishedResponse>builder().result(versionService.replaceCurrentActivity(
                roadmapId, withPathIdentity, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @GetMapping("/published")
    @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
    public ApiResponse<RoadmapPublishedResponse> getCurrent(@PathVariable String roadmapId) {
        return ApiResponse.<RoadmapPublishedResponse>builder().result(versionService.getCurrent(roadmapId)).build();
    }

    @GetMapping("/publish-conflicts")
    @PreAuthorize("hasRole('TEACHER')")
    @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
    public ApiResponse<List<com.techmap.roadmap.dto.response.roadmap.RoadmapAttachmentConflictResponse>> getPublishConflicts(
            @PathVariable String roadmapId) {
        return ApiResponse.<List<com.techmap.roadmap.dto.response.roadmap.RoadmapAttachmentConflictResponse>>builder()
                .result(versionService.getAttachmentConflicts(roadmapId)).build();
    }

    @GetMapping("/versions/latest")
    @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
    public ApiResponse<RoadmapVersionResponse> getLatest(@PathVariable String roadmapId) {
        return ApiResponse.<RoadmapVersionResponse>builder()
                .result(versionService.getLatest(roadmapId))
                .build();
    }

    @GetMapping("/versions/{roadmapVersionId}")
    @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
    public ApiResponse<RoadmapVersionResponse> getVersion(
            @PathVariable String roadmapId,
            @PathVariable String roadmapVersionId) {
        return ApiResponse.<RoadmapVersionResponse>builder()
                .result(versionService.getVersion(roadmapId, roadmapVersionId))
                .build();
    }
}
