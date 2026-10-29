package com.techmap.classes;

import com.techmap.roadmap.utils.AuthenticationUtil;
import com.techmap.shared.dto.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("api/classes/{classId}/allocations/{allocationId}/changes")
public class ClassRoadmapChangeController {
    private final ClassRoadmapChangeService service;

    @GetMapping("/teacher")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<ClassRoadmapChangeService.ChangeHistoryItem>> teacherHistory(
            @PathVariable String classId, @PathVariable String allocationId) {
        return ApiResponse.<List<ClassRoadmapChangeService.ChangeHistoryItem>>builder()
                .result(service.forTeacher(classId, allocationId, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @GetMapping("/student")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<List<ClassRoadmapChangeService.ChangeHistoryItem>> studentHistory(
            @PathVariable String classId, @PathVariable String allocationId) {
        return ApiResponse.<List<ClassRoadmapChangeService.ChangeHistoryItem>>builder()
                .result(service.forLearner(classId, allocationId, AuthenticationUtil.getUserIdFromToken())).build();
    }
}
