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
        return success(service.create(classId, request, AuthenticationUtil.getUserIdFromToken()));
    }

    @PutMapping("/{allocationId}/requirements")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<AllocationResponse> requirements(@PathVariable String classId, @PathVariable String allocationId,
            @Valid @RequestBody RequirementsRequest request) {
        return success(service.setRequirements(classId, allocationId, request.requirements(), AuthenticationUtil.getUserIdFromToken()));
    }

    @GetMapping("/{allocationId}/published")
    public ApiResponse<PublishedAllocationResponse> getPublished(@PathVariable String classId, @PathVariable String allocationId) {
        return success(service.getPublished(classId, allocationId, AuthenticationUtil.getUserIdFromToken()));
    }

    @PutMapping("/{allocationId}/schedule")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<AllocationResponse> schedule(@PathVariable String classId, @PathVariable String allocationId,
            @Valid @RequestBody ScheduleRequest request) {
        return success(service.setSchedule(classId, allocationId, request, AuthenticationUtil.getUserIdFromToken()));
    }

    @GetMapping("/{allocationId}/learning-items")
    public ApiResponse<List<AllocationActivity>> learningItems(@PathVariable String classId, @PathVariable String allocationId) {
        return success(service.learningItems(classId, allocationId, AuthenticationUtil.getUserIdFromToken()));
    }

    @GetMapping("/{allocationId}/learning-progress")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<LearningProgressResponse> learningProgress(@PathVariable String classId, @PathVariable String allocationId) {
        return success(service.learningProgress(classId, allocationId, AuthenticationUtil.getUserIdFromToken()));
    }

    @GetMapping("/{allocationId}/students/{studentId}/learning-progress")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<LearningProgressResponse> teacherLearningProgress(@PathVariable String classId,
            @PathVariable String allocationId, @PathVariable String studentId) {
        return success(service.teacherLearningProgress(classId, allocationId, studentId,
                AuthenticationUtil.getUserIdFromToken()));
    }

    private <T> ApiResponse<T> success(T result) { return ApiResponse.<T>builder().result(result).build(); }
}
