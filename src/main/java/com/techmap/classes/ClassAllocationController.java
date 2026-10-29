package com.techmap.classes;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static com.techmap.classes.AllocationDtos.*;

@RestController
@RequestMapping("/api/classes/{classId}/legacy-allocations")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
public class ClassAllocationController {
    private final ClassAllocationService service;
    @GetMapping
    public ApiResponse<List<AllocationResponse>> list(@PathVariable String classId) {
        return success(service.list(classId, userId()));
    }
    @GetMapping("/{allocationId}")
    public ApiResponse<AllocationResponse> detail(@PathVariable String classId, @PathVariable String allocationId) {
        return success(service.detail(classId, allocationId, userId()));
    }
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<AllocationResponse> create(@PathVariable String classId, @RequestBody CreateRequest request) {
        return success(service.create(classId, request, userId()));
    }
    @PutMapping("/{allocationId}/version")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<AllocationResponse> switchVersion(@PathVariable String classId, @PathVariable String allocationId,
                                                       @RequestBody SwitchRequest request) {
        return success(service.switchVersion(classId, allocationId, request, userId()));
    }
    @PutMapping("/{allocationId}/schedule")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<AllocationResponse> schedule(@PathVariable String classId, @PathVariable String allocationId,
                                                  @RequestBody ScheduleRequest request) {
        return success(service.schedule(classId, allocationId, request, userId()));
    }
    @PostMapping("/{allocationId}/notifications/retry")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Void> retry(@PathVariable String classId, @PathVariable String allocationId) {
        service.retryNotifications(classId, allocationId, userId()); return success(null);
    }
    private String userId() { return AuthenticationUtil.getUserIdFromToken(); }
    private <T> ApiResponse<T> success(T value) { return ApiResponse.<T>builder().result(value).build(); }
}
