package com.techmap.roadmap.controller;

import com.techmap.roadmap.dto.request.roadmapcategory.RoadmapCategoryGroupRequest;
import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryGroupResponse;
import com.techmap.roadmap.service.impl.RoadmapCategoryGroupService;
import com.techmap.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("api/roadmap-category/groups")
public class RoadmapCategoryGroupController {
    private final RoadmapCategoryGroupService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER', 'ADMIN')")
    public ApiResponse<List<RoadmapCategoryGroupResponse>> list() {
        return ApiResponse.<List<RoadmapCategoryGroupResponse>>builder().result(service.list()).build();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<RoadmapCategoryGroupResponse> create(@Valid @RequestBody RoadmapCategoryGroupRequest request) {
        return ApiResponse.<RoadmapCategoryGroupResponse>builder().result(service.create(request)).message("Category group created").build();
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<RoadmapCategoryGroupResponse> update(@PathVariable String id, @Valid @RequestBody RoadmapCategoryGroupRequest request) {
        return ApiResponse.<RoadmapCategoryGroupResponse>builder().result(service.update(id, request)).message("Category group updated").build();
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Boolean> delete(@PathVariable String id) {
        service.delete(id);
        return ApiResponse.<Boolean>builder().result(true).message("Category group deleted").build();
    }
}
