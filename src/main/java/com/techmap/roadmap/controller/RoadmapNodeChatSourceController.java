package com.techmap.roadmap.controller;

import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.learning.mylearning.MyLearningAccess;
import com.techmap.roadmap.service.NodeSourceProjection;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.exception.*;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.*;

/** Read-only legacy CURRENT source. No tracking writes, assessments, or cross-service DB reads. */
@RestController
@RequestMapping("/api/roadmap")
@RequiredArgsConstructor
public class RoadmapNodeChatSourceController {
    private final RoadMapRepository roadmaps;
    private final MyLearningAccess learningAccess;
    static final int MAX_NEIGHBORS_PER_SIDE = 3;
    static final int MAX_EXCERPT_CHARS = 400;

    /** Original four fields keep their meaning; the rest only orient the model and are never lesson content. */
    public record Source(String roadmapId, String nodeId, String revision, String plainText,
            String roadmapName, String nodeLabel, List<Neighbor> neighbors) {}
    public record Neighbor(String nodeId, String label, String relation, String excerpt) {}

    @GetMapping(path = "/{roadmapId}/nodes/{nodeId}/chat-source", params = "published=true")
    @PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
    public ApiResponse<Source> publishedSource(@PathVariable String roadmapId, @PathVariable String nodeId) {
        String user = AuthenticationUtil.getUserIdFromToken();
        var published = learningAccess.load(user, roadmapId, null).published();
        var node = Optional.ofNullable(published.nodes()).orElse(List.of()).stream()
                .filter(candidate -> candidate != null && nodeId.equals(candidate.getNodeId())).findFirst()
                .orElseThrow(() -> new AppException(ErrorCode.CHAT_SOURCE_NOT_FOUND));
        var projection = NodeSourceProjection.project(node.getContent(), published.checkpointSequence());
        return ApiResponse.<Source>builder().result(new Source(roadmapId, nodeId, projection.revision(), projection.plainText(),
                published.name(), node.getLabel(), neighbors(published.nodes(), published.edges(), nodeId, published.checkpointSequence()))).build();
    }

    @GetMapping(path = "/{roadmapId}/nodes/{nodeId}/chat-source", params = "!published")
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
        return ApiResponse.<Source>builder().result(new Source(roadmapId, nodeId, projection.revision(), projection.plainText(),
                root.getName(), node.getLabel(), neighbors(root, nodeId))).build();
    }

    /** Direct predecessors/successors from the same already-authorized document; dangling edges are ignored. */
    private static List<Neighbor> neighbors(com.techmap.roadmap.entity.RoadMap root, String nodeId) {
        return neighbors(root.getNodes(), root.getEdges(), nodeId, root.getSourceRevision());
    }

    private static List<Neighbor> neighbors(List<com.techmap.roadmap.entity.Node> nodes, List<com.techmap.roadmap.entity.Edge> edges,
            String nodeId, Long revision) {
        var byId = new LinkedHashMap<String, com.techmap.roadmap.entity.Node>();
        for (var n : Optional.ofNullable(nodes).orElse(List.of())) if (n != null && n.getNodeId() != null) byId.putIfAbsent(n.getNodeId(), n);
        var result = new ArrayList<Neighbor>();
        var safeEdges = Optional.ofNullable(edges).orElse(List.of());
        addNeighbors(result, safeEdges.stream().filter(e -> e != null && nodeId.equals(e.getTarget())).map(com.techmap.roadmap.entity.Edge::getSource).toList(), byId, "PREVIOUS", nodeId, revision);
        addNeighbors(result, safeEdges.stream().filter(e -> e != null && nodeId.equals(e.getSource())).map(com.techmap.roadmap.entity.Edge::getTarget).toList(), byId, "NEXT", nodeId, revision);
        return result;
    }

    private static void addNeighbors(List<Neighbor> out, List<String> ids, Map<String, com.techmap.roadmap.entity.Node> byId,
            String relation, String self, Long revision) {
        int added = 0;
        var seen = new HashSet<String>();
        for (String id : ids) {
            if (added >= MAX_NEIGHBORS_PER_SIDE) break;
            var other = byId.get(id);
            if (other == null || self.equals(id) || !seen.add(id)) continue;
            out.add(new Neighbor(id, other.getLabel(), relation, excerpt(other.getContent(), revision)));
            added++;
        }
    }

    private static String excerpt(String content, Long revision) {
        String text = NodeSourceProjection.project(content, revision).plainText().replaceAll("\\s+", " ").strip();
        if (text.length() <= MAX_EXCERPT_CHARS) return text;
        int end = MAX_EXCERPT_CHARS;
        if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return text.substring(0, end).strip();
    }
}
