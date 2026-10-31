package com.techmap.roadmap.controller;

import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.NodeSourceProjection;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.exception.*;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.*;

/** Read-only legacy CURRENT source. No tracking writes, assessments, or cross-service DB reads. */
@RestController
@RequestMapping("/api/roadmap")
@RequiredArgsConstructor
public class RoadmapNodeChatSourceController {
    private final RoadMapRepository roadmaps;
    public record Source(String roadmapId, String nodeId, String revision, String plainText) {}

    @GetMapping("/{roadmapId}/nodes/{nodeId}/chat-source")
    public ApiResponse<Source> source(@PathVariable String roadmapId, @PathVariable String nodeId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        String user = AuthenticationUtil.getUserIdFromToken();
        var root = roadmaps.findByIdAndIsDeletedFalse(roadmapId)
                .orElseThrow(() -> new AppException(ErrorCode.CHAT_SOURCE_NOT_FOUND));
        boolean allowed = Objects.equals(user, root.getOwnerId()) || root.getScope() == EAccessStatusRoadmap.PUBLIC
                || (root.getPermissions() != null && root.getPermissions().stream().anyMatch(p -> Objects.equals(user, p.getUserId())
                    && (p.getPermission() == ERoadMapPermission.VIEW || p.getPermission() == ERoadMapPermission.EDIT)));
        if (!allowed) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        var node = Optional.ofNullable(root.getNodes()).orElse(List.of()).stream().filter(n -> nodeId.equals(n.getNodeId())).findFirst()
                .orElseThrow(() -> new AppException(ErrorCode.CHAT_SOURCE_NOT_FOUND));
        var projection = NodeSourceProjection.project(node.getContent(), root.getSourceRevision());
        return ApiResponse.<Source>builder().result(new Source(roadmapId, nodeId, projection.revision(), projection.plainText())).build();
    }
}
