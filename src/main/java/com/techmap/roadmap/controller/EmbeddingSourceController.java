package com.techmap.roadmap.controller;

import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.NodeSourceProjection;
import java.util.List;
import java.util.Objects;
import java.util.HashSet;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Internal CURRENT snapshot; access is controlled by the dedicated security chain. */
@RestController
@RequestMapping("/internal/embedding-sources")
@RequiredArgsConstructor
public class EmbeddingSourceController {
    private final RoadMapRepository roadmaps;

    public record SourceNode(String nodeId, String sourceRevision, String plainText, String rawContentHash) {}
    public record Snapshot(String roadmapId, Long roadmapRevision, String state, List<SourceNode> nodes) {}

    @GetMapping("/{roadmapId}")
    public Snapshot snapshot(@PathVariable String roadmapId) {
        var roadmap = roadmaps.findById(roadmapId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Long revision = roadmap.getSourceRevision();
        if (Boolean.TRUE.equals(roadmap.getIsDeleted())) {
            // An unversioned deletion cannot safely fence an older ingest event.
            if (revision == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Unversioned tombstone");
            return new Snapshot(roadmapId, revision, "DELETED", List.of());
        }
        var nodeIds = new HashSet<String>();
        List<SourceNode> nodes = Objects.requireNonNullElse(roadmap.getNodes(), List.<Node>of()).stream()
                .map(node -> {
                    if (node == null || node.getNodeId() == null || node.getNodeId().isBlank() || !nodeIds.add(node.getNodeId())) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "Invalid node identity");
                    }
                    var projection = NodeSourceProjection.project(node.getContent(), revision);
                    return new SourceNode(node.getNodeId(), projection.revision(), projection.plainText(), projection.rawContentHash());
                }).toList();
        return new Snapshot(roadmapId, revision, "ACTIVE", nodes);
    }
}
