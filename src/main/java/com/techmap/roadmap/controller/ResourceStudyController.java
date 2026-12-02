package com.techmap.roadmap.controller;

import com.techmap.roadmap.service.impl.ResourceStudyService;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
@RequestMapping("/api/roadmaps/{roadmapId}/nodes/{nodeId}/resources/{resourceId}/study")
public class ResourceStudyController {
    private final ResourceStudyService service;

    public record EventRequest(String eventId, ResourceStudyService.ContentStartEvidence startEvidence) {
        public EventRequest(String eventId) { this(eventId, null); }
    }

    @GetMapping("/evidence")
    public ApiResponse<ResourceStudyService.Evidence> evidence(@PathVariable String roadmapId,
            @PathVariable String nodeId, @PathVariable String resourceId,
            @RequestParam(required = false) String allocationId) {
        return ok(service.get(roadmapId, nodeId, resourceId, allocationId, user()));
    }

    @PostMapping("/sessions")
    @PreAuthorize("hasRole('STUDENT') or (#resourceId != '__node_content__' and hasRole('TEACHER'))")
    public ApiResponse<ResourceStudyService.Evidence> open(@PathVariable String roadmapId,
            @PathVariable String nodeId, @PathVariable String resourceId,
            @RequestParam(required = false) String allocationId, @RequestBody EventRequest event) {
        return ok(service.open(roadmapId, nodeId, resourceId, allocationId,
                event == null ? null : event.eventId(), event == null ? null : event.startEvidence(), user()));
    }

    @PostMapping("/sessions/{sessionId}/activity")
    @PreAuthorize("hasRole('STUDENT') or (#resourceId != '__node_content__' and hasRole('TEACHER'))")
    public ApiResponse<ResourceStudyService.Evidence> activity(@PathVariable String roadmapId,
            @PathVariable String nodeId, @PathVariable String resourceId, @PathVariable String sessionId,
            @RequestParam(required = false) String allocationId,
            @RequestBody ResourceStudyService.Position request) {
        return ok(service.position(roadmapId, nodeId, resourceId, allocationId, sessionId, request, user()));
    }

    @PostMapping("/sessions/{sessionId}/video-pulse")
    @PreAuthorize("hasRole('STUDENT') or (hasRole('TEACHER') and (#allocationId == null or #allocationId.isBlank()))")
    public ApiResponse<ResourceStudyService.Evidence> videoPulse(@PathVariable String roadmapId,
            @PathVariable String nodeId, @PathVariable String resourceId, @PathVariable String sessionId,
            @RequestParam(required = false) String allocationId,
            @RequestBody ResourceStudyService.VideoPulse request) {
        return ok(service.videoPulse(roadmapId, nodeId, resourceId, allocationId, sessionId, request, user()));
    }

    @PostMapping("/sessions/{sessionId}/reached-end")
    public ApiResponse<ResourceStudyService.Evidence> reachedEnd(@PathVariable String roadmapId,
            @PathVariable String nodeId, @PathVariable String resourceId, @PathVariable String sessionId,
            @RequestParam(required = false) String allocationId, @RequestBody EventRequest event) {
        return ok(service.reachedEnd(roadmapId, nodeId, resourceId, allocationId, sessionId,
                event == null ? null : event.eventId(), user()));
    }

    @PostMapping("/sessions/{sessionId}/complete")
    public ApiResponse<ResourceStudyService.Evidence> complete(@PathVariable String roadmapId,
            @PathVariable String nodeId, @PathVariable String resourceId, @PathVariable String sessionId,
            @RequestParam(required = false) String allocationId, @RequestBody EventRequest event) {
        return ok(service.complete(roadmapId, nodeId, resourceId, allocationId, sessionId,
                event == null ? null : event.eventId(), user()));
    }

    @PostMapping("/confirm-complete")
    @PreAuthorize("hasRole('STUDENT') or (hasRole('TEACHER') and (#allocationId == null or #allocationId.isBlank()))")
    public ApiResponse<ResourceStudyService.Evidence> confirmComplete(@PathVariable String roadmapId,
            @PathVariable String nodeId, @PathVariable String resourceId,
            @RequestParam(required = false) String allocationId, @RequestBody EventRequest event) {
        return ok(service.confirmComplete(roadmapId, nodeId, resourceId, allocationId,
                event == null ? null : event.eventId(), user()));
    }

    @PostMapping("/sessions/{sessionId}/close")
    public ApiResponse<ResourceStudyService.Evidence> close(@PathVariable String roadmapId,
            @PathVariable String nodeId, @PathVariable String resourceId, @PathVariable String sessionId,
            @RequestParam(required = false) String allocationId) {
        return ok(service.close(roadmapId, nodeId, resourceId, allocationId, sessionId, user()));
    }

    private String user() { return AuthenticationUtil.getUserIdFromToken(); }
    private static <T> ApiResponse<T> ok(T result) { return ApiResponse.<T>builder().result(result).build(); }
}
