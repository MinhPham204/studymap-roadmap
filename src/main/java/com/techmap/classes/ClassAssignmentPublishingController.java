package com.techmap.classes;

import com.techmap.roadmap.utils.AuthenticationUtil;
import com.techmap.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@PreAuthorize("hasRole('TEACHER')")
@RequestMapping("api/classes/{classId}/allocations/{allocationId}/assignments")
public class ClassAssignmentPublishingController {
    private final ClassAssignmentPublishingService service;

    @GetMapping("/compose")
    public ApiResponse<ClassAssignmentPublishingService.Workspace> workspace(@PathVariable String classId, @PathVariable String allocationId) {
        return ApiResponse.<ClassAssignmentPublishingService.Workspace>builder().result(
                service.workspace(classId, allocationId, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @PostMapping("/drafts")
    public ApiResponse<ClassAssignmentPublishingService.Draft> save(@PathVariable String classId, @PathVariable String allocationId,
            @Valid @RequestBody ClassAssignmentPublishingService.SaveRequest request) {
        return ApiResponse.<ClassAssignmentPublishingService.Draft>builder().result(
                service.save(classId, allocationId, request, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @PostMapping("/publish")
    public ApiResponse<ClassAssignmentPublishingService.Publication> publish(@PathVariable String classId, @PathVariable String allocationId,
            @Valid @RequestBody ClassAssignmentPublishingService.PublishRequest request) {
        return ApiResponse.<ClassAssignmentPublishingService.Publication>builder().result(
                service.publish(classId, allocationId, request, AuthenticationUtil.getUserIdFromToken())).build();
    }
}
