package com.techmap.roadmap.controller;

import com.techmap.roadmap.config.aop.annotation.CheckRoadmapOwner;
import com.techmap.roadmap.config.aop.annotation.RequireEditAccess;
import com.techmap.roadmap.service.impl.VideoQuizGateService;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class VideoQuizGateController {
    private final VideoQuizGateService service;

    public record ConfigureRequest(List<String> requiredVideoResourceIds) { }

    @PutMapping("/api/roadmap/{roadmapId}/draft/attachments/{logicalActivityId}/video-gate")
    @PreAuthorize("hasRole('TEACHER')")
    @RequireEditAccess(roadmapIdParam = "roadmapId")
    public ApiResponse<List<String>> draft(@PathVariable String roadmapId, @PathVariable String logicalActivityId,
                                            @RequestBody ConfigureRequest request) {
        return ok(service.configureDraft(roadmapId, logicalActivityId, request.requiredVideoResourceIds()));
    }

    @PutMapping("/api/roadmap/{roadmapId}/published/attachments/{logicalActivityId}/video-gate")
    @PreAuthorize("hasRole('TEACHER')")
    @CheckRoadmapOwner(roadmapIdParam = "roadmapId")
    public ApiResponse<List<String>> published(@PathVariable String roadmapId, @PathVariable String logicalActivityId,
                                                @RequestBody ConfigureRequest request) {
        return ok(service.configurePublished(roadmapId, logicalActivityId, request.requiredVideoResourceIds()));
    }

    @PutMapping("/api/classes/{classId}/allocations/{allocationId}/activities/{placementId}/video-gate")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<String>> placement(@PathVariable String classId, @PathVariable String allocationId,
                                                @PathVariable String placementId, @RequestBody ConfigureRequest request) {
        return ok(service.configurePlacement(classId, allocationId, placementId,
                request.requiredVideoResourceIds(), AuthenticationUtil.getUserIdFromToken()));
    }

    private static <T> ApiResponse<T> ok(T value) { return ApiResponse.<T>builder().result(value).build(); }
}
