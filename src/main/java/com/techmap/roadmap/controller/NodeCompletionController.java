package com.techmap.roadmap.controller;

import com.techmap.roadmap.dto.response.roadmap.NodeTrackingResponse;
import com.techmap.roadmap.service.impl.NodeCompletionService;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@PreAuthorize("hasRole('STUDENT') or (hasRole('TEACHER') and (#allocationId == null or #allocationId.isBlank()))")
@RequestMapping("api/roadmap-tracking-progress")
public class NodeCompletionController {
    private final NodeCompletionService service;

    @PostMapping("/{roadmapId}/{nodeId}/reconcile-completion")
    public ApiResponse<NodeTrackingResponse> reconcile(@PathVariable String roadmapId,
            @PathVariable String nodeId, @RequestParam(required = false) String allocationId) {
        return ApiResponse.<NodeTrackingResponse>builder()
                .message("Node completion reconciled from server evidence")
                .result(service.reconcile(roadmapId, nodeId, allocationId, AuthenticationUtil.getUserIdFromToken()))
                .build();
    }
}
