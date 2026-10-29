package com.techmap.learning.controller;

import com.techmap.learning.dto.request.RequestRedoRequest;
import com.techmap.learning.dto.response.RedoRequirementResponse;
import com.techmap.learning.service.LearningRedoRequirementService;
import com.techmap.roadmap.utils.AuthenticationUtil;
import com.techmap.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("api/classes/{classId}/allocations/{allocationId}/redo-requirements")
public class LearningRedoRequirementController {
    private final LearningRedoRequirementService service;

    @PostMapping
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<RedoRequirementResponse>> request(@PathVariable String classId,
            @PathVariable String allocationId, @Valid @RequestBody RequestRedoRequest request) {
        return ApiResponse.<List<RedoRequirementResponse>>builder().result(
                service.request(classId, allocationId, request, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @GetMapping("/teacher")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<RedoRequirementResponse>> teacher(@PathVariable String classId,
            @PathVariable String allocationId) {
        return ApiResponse.<List<RedoRequirementResponse>>builder().result(
                service.listForTeacher(classId, allocationId, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @GetMapping("/student")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<List<RedoRequirementResponse>> student(@PathVariable String classId,
            @PathVariable String allocationId) {
        return ApiResponse.<List<RedoRequirementResponse>>builder().result(
                service.listForStudent(classId, allocationId, AuthenticationUtil.getUserIdFromToken())).build();
    }
}
