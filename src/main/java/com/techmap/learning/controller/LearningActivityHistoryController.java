package com.techmap.learning.controller;

import com.techmap.learning.dto.response.ActivityResultHistoryItem;
import com.techmap.learning.service.LearningActivityHistoryService;
import com.techmap.roadmap.utils.AuthenticationUtil;
import com.techmap.shared.dto.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("api/classes/{classId}/allocations/{allocationId}/activities/{logicalActivityId}/results")
public class LearningActivityHistoryController {
    private final LearningActivityHistoryService service;

    @GetMapping("/teacher")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<ActivityResultHistoryItem>> teacher(@PathVariable String classId,
            @PathVariable String allocationId, @PathVariable String logicalActivityId,
            @RequestParam(required = false) String studentId) {
        return ApiResponse.<List<ActivityResultHistoryItem>>builder().result(service.forTeacher(classId, allocationId,
                logicalActivityId, studentId, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @GetMapping("/student")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<List<ActivityResultHistoryItem>> student(@PathVariable String classId,
            @PathVariable String allocationId, @PathVariable String logicalActivityId) {
        return ApiResponse.<List<ActivityResultHistoryItem>>builder().result(service.forStudent(classId, allocationId,
                logicalActivityId, AuthenticationUtil.getUserIdFromToken())).build();
    }
}
