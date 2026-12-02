package com.techmap.roadmap.controller;

import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only proof that the caller may author a node, plus the few labels needed to draft its content.
 * Requires ownership or EDIT; never initialises or writes the Draft or the roadmap.
 */
@RestController
@RequestMapping("/api/roadmap")
@RequiredArgsConstructor
public class RoadmapNodeAuthoringContextController {
    private final RoadMapRepository roadmaps;
    private final MongoTemplate mongoTemplate;

    public record AuthoringContext(String roadmapId, String nodeId, String roadmapName, String roadmapDescription,
            String nodeLabel) {}

    @GetMapping("/{roadmapId}/nodes/{nodeId}/authoring-context")
    public ApiResponse<AuthoringContext> authoringContext(@PathVariable String roadmapId, @PathVariable String nodeId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken)
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        String user = AuthenticationUtil.getUserIdFromToken();
        RoadMap root = roadmaps.findByIdAndIsDeletedFalse(roadmapId)
                .orElseThrow(() -> new AppException(ErrorCode.CHAT_SOURCE_NOT_FOUND));
        // Permission is decided before the node is looked up, so outsiders cannot probe node ids.
        if (!canEdit(root, user)) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);

        // The editor saves to the Draft, so it holds the newest labels. The current roadmap only fills the gaps.
        Optional<RoadmapDraft> draft = Optional.ofNullable(mongoTemplate.findById(roadmapId, RoadmapDraft.class));
        Node node = draft.flatMap(d -> find(d.getNodes(), nodeId))
                .or(() -> find(root.getNodes(), nodeId))
                .orElseThrow(() -> new AppException(ErrorCode.CHAT_SOURCE_NOT_FOUND));
        String name = draft.map(RoadmapDraft::getName).orElse(root.getName());
        String description = draft.map(RoadmapDraft::getDescription).orElse(root.getDescription());
        return ApiResponse.<AuthoringContext>builder()
                .result(new AuthoringContext(roadmapId, nodeId, name, description, node.getLabel())).build();
    }

    private static boolean canEdit(RoadMap root, String user) {
        return Objects.equals(user, root.getOwnerId()) || (root.getPermissions() != null && root.getPermissions().stream()
                .anyMatch(p -> Objects.equals(user, p.getUserId()) && p.getPermission() == ERoadMapPermission.EDIT));
    }

    private static Optional<Node> find(List<Node> nodes, String nodeId) {
        return Optional.ofNullable(nodes).orElse(List.of()).stream()
                .filter(n -> n != null && nodeId.equals(n.getNodeId())).findFirst();
    }
}
