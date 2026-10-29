package com.techmap.classes;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class AssignedRoadmapController {
    private final ClassAllocationService service;

    @GetMapping("/api/assigned-roadmaps")
    @PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
    public ApiResponse<List<AllocationDtos.AssignedRoadmap>> assigned() {
        return ApiResponse.<List<AllocationDtos.AssignedRoadmap>>builder()
                .result(service.assignedRoadmaps(AuthenticationUtil.getUserIdFromToken())).build();
    }
}
