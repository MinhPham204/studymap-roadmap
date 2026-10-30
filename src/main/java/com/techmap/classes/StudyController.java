package com.techmap.classes;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/classes/{classId}/legacy-allocations/{allocationId}/study/{versionId}")
@PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
@RequiredArgsConstructor
public class StudyController {
    private final StudyPlanService plans;
    private final StudyEvidenceService evidence;
    private final StudyProgressService progress;
    public record TrackingRequest(@jakarta.validation.constraints.NotNull com.techmap.roadmap.enums.ENodeStatus status) {}
    @GetMapping("/tracking")
    public ApiResponse<?> tracking(@PathVariable String classId, @PathVariable String allocationId, @PathVariable String versionId) {
        return ok(progress.tracking(classId, allocationId, versionId, user()));
    }
    @PatchMapping("/nodes/{nodeId}/tracking")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<?> track(@PathVariable String classId, @PathVariable String allocationId, @PathVariable String versionId,
                               @PathVariable String nodeId, @jakarta.validation.Valid @RequestBody TrackingRequest request) {
        return ok(progress.track(classId, allocationId, versionId, nodeId, request.status(), user()));
    }
    @GetMapping("/plan")
    public ApiResponse<?> plan(@PathVariable String classId, @PathVariable String allocationId, @PathVariable String versionId) {
        return ok(plans.get(classId, allocationId, versionId, user()));
    }
    @PutMapping("/plan")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<?> save(@PathVariable String classId, @PathVariable String allocationId, @PathVariable String versionId,
                              @RequestBody StudyPlan.SaveRequest request) {
        return ok(plans.save(classId, allocationId, versionId, request, user()));
    }
    @PostMapping("/heartbeat")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<?> heartbeat(@PathVariable String classId, @PathVariable String allocationId, @PathVariable String versionId,
                                   @RequestBody StudyEvidenceService.Heartbeat request) {
        return ok(evidence.heartbeat(classId, allocationId, versionId, request, user()));
    }
    @PostMapping("/documents/{activityKey}/confirm")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<?> confirm(@PathVariable String classId, @PathVariable String allocationId, @PathVariable String versionId,
                                 @PathVariable String activityKey) {
        return ok(evidence.confirm(classId, allocationId, versionId, activityKey, user()));
    }
    @GetMapping("/progress")
    public ApiResponse<?> progress(@PathVariable String classId, @PathVariable String allocationId, @PathVariable String versionId,
                                  @RequestParam(required = false) String studentId) {
        return ok(progress.get(classId, allocationId, versionId, studentId == null ? user() : studentId, user()));
    }
    private String user() { return AuthenticationUtil.getUserIdFromToken(); }
    private ApiResponse<?> ok(Object value) { return ApiResponse.builder().result(value).build(); }
}
