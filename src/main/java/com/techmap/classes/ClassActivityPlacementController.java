package com.techmap.classes;

import com.techmap.roadmap.utils.AuthenticationUtil;
import com.techmap.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("api/classes/{classId}/allocations/{allocationId}/activities")
public class ClassActivityPlacementController {
    private final ClassActivityPlacementService service;
    private final ClassActivityCreationService creationService;

    @PostMapping("/create")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassActivityPlacement> createAndPlace(@PathVariable String classId,
            @PathVariable String allocationId, @Valid @RequestBody CreateClassActivityRequest request) {
        return ApiResponse.<ClassActivityPlacement>builder().result(creationService.createAndPlace(classId,
                allocationId, request, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @PostMapping("/from-library")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassActivityPlacement> placeFromLibrary(@PathVariable String classId,
            @PathVariable String allocationId, @Valid @RequestBody ClassActivityLibraryRequest request) {
        return ApiResponse.<ClassActivityPlacement>builder().result(creationService.placeFromLibrary(classId,
                allocationId, request, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @PostMapping
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassActivityPlacement> place(@PathVariable String classId, @PathVariable String allocationId,
            @Valid @RequestBody ClassActivityPlacementRequest request) {
        return ApiResponse.<ClassActivityPlacement>builder().result(
                service.place(classId, allocationId, request, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @DeleteMapping("/{placementId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassActivityPlacement> removeNodeQuiz(@PathVariable String classId,
            @PathVariable String allocationId, @PathVariable String placementId) {
        return ApiResponse.<ClassActivityPlacement>builder().result(
                service.removeNodeQuiz(classId, allocationId, placementId, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @PatchMapping("/{placementId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassActivityPlacement> replaceAsset(@PathVariable String classId,
            @PathVariable String allocationId, @PathVariable String placementId,
            @Valid @RequestBody PatchClassActivityPlacementRequest request) {
        return ApiResponse.<ClassActivityPlacement>builder().result(service.replaceAsset(classId, allocationId,
                placementId, request, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @PutMapping("/shared/{logicalActivityId}/override")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassActivityPlacement> overridePublishedActivity(@PathVariable String classId,
            @PathVariable String allocationId, @PathVariable String logicalActivityId,
            @Valid @RequestBody OverridePublishedActivityRequest request) {
        return ApiResponse.<ClassActivityPlacement>builder().result(service.overridePublishedActivity(classId,
                allocationId, logicalActivityId, request, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @GetMapping("/teacher")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<ClassActivityPlacement>> listForTeacher(@PathVariable String classId,
            @PathVariable String allocationId) {
        return ApiResponse.<List<ClassActivityPlacement>>builder().result(
                service.listForTeacher(classId, allocationId, AuthenticationUtil.getUserIdFromToken())).build();
    }

    @GetMapping("/student")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<List<ClassActivityPlacement>> listForStudent(@PathVariable String classId,
            @PathVariable String allocationId) {
        return ApiResponse.<List<ClassActivityPlacement>>builder().result(
                service.listForLearner(classId, allocationId, AuthenticationUtil.getUserIdFromToken())).build();
    }
}
