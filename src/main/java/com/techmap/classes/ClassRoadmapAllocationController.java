package com.techmap.classes;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.techmap.classes.ClassRoadmapAllocationDtos.*;

@RestController
@RequestMapping("/api/classes/{classId}/allocations")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
public class ClassRoadmapAllocationController {
    private final ClassRoadmapAllocationService service;

    @GetMapping
    public ApiResponse<List<AllocationResponse>> list(@PathVariable String classId) {
        return success(service.list(classId, AuthenticationUtil.getUserIdFromToken()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<AllocationResponse> create(@PathVariable String classId, @Valid @RequestBody CreateRequest request) {
        return success(service.create(classId, request.roadmapId(), AuthenticationUtil.getUserIdFromToken()));
    }

    @GetMapping("/{allocationId}/published")
    public ApiResponse<PublishedAllocationResponse> getPublished(@PathVariable String classId, @PathVariable String allocationId) {
        return success(service.getPublished(classId, allocationId, AuthenticationUtil.getUserIdFromToken()));
    }

    private <T> ApiResponse<T> success(T result) { return ApiResponse.<T>builder().result(result).build(); }
}
