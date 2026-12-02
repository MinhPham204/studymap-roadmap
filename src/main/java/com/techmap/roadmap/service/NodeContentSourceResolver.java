package com.techmap.roadmap.service;

import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.service.impl.RoadmapDraftService;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class NodeContentSourceResolver {
    private final MongoTemplate mongo;
    private final RoadmapDraftService drafts;
    private final RoadmapVersionService versions;

    public enum Kind { DRAFT, PUBLISHED }

    public record Content(Kind kind, String name, List<Node> nodes, List<Edge> edges) {}

    public Content resolve(RoadMap roadmap, String userId) {
        boolean owner = Objects.equals(userId, roadmap.getOwnerId());
        var permissions = Objects.requireNonNullElse(roadmap.getPermissions(),
                List.<com.techmap.roadmap.entity.RoadMapAccessPermission>of());
        boolean editor = owner || permissions.stream().anyMatch(permission ->
                userId.equals(permission.getUserId()) && permission.getPermission() == ERoadMapPermission.EDIT);
        if (editor) {
            var draft = draft(roadmap);
            return new Content(Kind.DRAFT, draft.getName(), draft.getNodes(), draft.getEdges());
        }
        boolean reader = roadmap.getScope() == EAccessStatusRoadmap.PUBLIC || permissions.stream().anyMatch(permission ->
                userId.equals(permission.getUserId()) && permission.getPermission() == ERoadMapPermission.VIEW);
        if (!reader) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);

        try {
            var published = versions.getCurrent(roadmap.getId());
            return new Content(Kind.PUBLISHED, published.name(), published.nodes(), published.edges());
        } catch (AppException missing) {
            if (missing.getErrorCode() != ErrorCode.ROADMAP_VERSION_NOT_FOUND) throw missing;
            throw new AppException(ErrorCode.CHAT_SOURCE_NOT_FOUND);
        }
    }

    public RoadmapDraft draft(RoadMap roadmap) {
        var existing = mongo.findById(roadmap.getId(), RoadmapDraft.class);
        return existing == null ? drafts.seedFromRoadmap(roadmap) : existing;
    }
}
