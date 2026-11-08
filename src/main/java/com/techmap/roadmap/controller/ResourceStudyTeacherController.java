package com.techmap.roadmap.controller;

import com.techmap.roadmap.service.impl.ResourceStudyService;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@PreAuthorize("hasRole('TEACHER')")
@RequestMapping("/api/classes/{classId}/allocations/{allocationId}/study-activity")
public class ResourceStudyTeacherController {
    private final ResourceStudyService service;

    @GetMapping
    public ApiResponse<List<ResourceStudyService.AllocationNodeActivity>> nodeActivity(
            @PathVariable String classId, @PathVariable String allocationId,
            @RequestParam String nodeId) {
        return ApiResponse.<List<ResourceStudyService.AllocationNodeActivity>>builder()
                .result(service.allocationNodeActivity(classId, allocationId, nodeId,
                        AuthenticationUtil.getUserIdFromToken()))
                .build();
    }
}
