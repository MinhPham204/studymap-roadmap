package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.response.roadmap.RoadmapPreviewResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapProgressResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapResponse;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Adds the optional list fields {@code preview}, {@code progress} and {@code updatedAt} to roadmap list responses.
 * People who can edit see the working copy; everyone else only sees the current Published content.
 */
@Component
@RequiredArgsConstructor
public class RoadmapCatalogEnricher {

    /** Which copy of a roadmap a list endpoint may show. */
    public enum Source {
        /** The caller owns every roadmap in the list. */
        OWNER,
        /** Working copy only when the caller owns or can edit that roadmap, Published otherwise. */
        BY_PERMISSION,
        /** Published content only, regardless of who calls. */
        PUBLISHED
    }

    static final int LABEL_MAX_LENGTH = 60;

    private final RoadmapUserNodeStatusRepository nodeStatusRepo;

    /**
     * @param roadmaps  entities of one page
     * @param responses responses in the same order as {@code roadmaps}
     * @param published current Published content that was explicitly published, by roadmap id
     * @param viewerId  caller id, or null for an anonymous caller
     */
    public void enrich(List<RoadMap> roadmaps, List<RoadmapResponse> responses,
            Map<String, RoadmapPublishedCurrent> published, String viewerId, Source source) {
        if (roadmaps == null || roadmaps.isEmpty() || roadmaps.size() != responses.size()) {
            return;
        }

        Map<String, Set<String>> doneNodeIdsByRoadmap = loadDoneNodeIds(roadmaps, viewerId);

        for (int i = 0; i < roadmaps.size(); i++) {
            RoadMap roadmap = roadmaps.get(i);
            RoadmapResponse response = responses.get(i);
            RoadmapPublishedCurrent publishedCurrent = published.get(roadmap.getId());

            List<Node> nodes;
            List<Edge> edges;
            if (usesWorkingCopy(roadmap, viewerId, source)) {
                nodes = roadmap.getNodes();
                edges = roadmap.getEdges();
                response.setUpdatedAt(latestChange(roadmap));
            } else if (publishedCurrent != null) {
                nodes = publishedCurrent.getNodes();
                edges = publishedCurrent.getEdges();
                response.setUpdatedAt(publishedCurrent.getPublishedAt());
            } else {
                continue;
            }

            response.setPreview(toPreview(nodes, edges));
            if (viewerId != null) {
                Set<String> done = doneNodeIdsByRoadmap.getOrDefault(roadmap.getId(), Collections.emptySet());
                response.setProgress(toProgress(nodes, done));
            }
        }
    }

    private boolean usesWorkingCopy(RoadMap roadmap, String viewerId, Source source) {
        switch (source) {
            case OWNER:
                return true;
            case PUBLISHED:
                return false;
            default:
                if (viewerId == null) {
                    return false;
                }
                if (viewerId.equals(roadmap.getOwnerId())) {
                    return true;
                }
                List<RoadMapAccessPermission> permissions = roadmap.getPermissions();
                return permissions != null && permissions.stream().anyMatch(permission -> permission != null
                        && viewerId.equals(permission.getUserId())
                        && permission.getPermission() == ERoadMapPermission.EDIT);
        }
    }

    private Map<String, Set<String>> loadDoneNodeIds(List<RoadMap> roadmaps, String viewerId) {
        if (viewerId == null) {
            return Collections.emptyMap();
        }
        List<String> ids = roadmaps.stream().map(RoadMap::getId).filter(Objects::nonNull).toList();
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        List<NodeProgressTracking> trackings = nodeStatusRepo
                .findAllByUserIdAndRoadmapIdInAndAllocationIdIsNull(viewerId, ids);
        Map<String, Set<String>> done = new HashMap<>();
        if (trackings == null) {
            return done;
        }
        for (NodeProgressTracking tracking : trackings) {
            if (tracking != null && tracking.getTrackingStatus() == ENodeStatus.DONE
                    && tracking.getRoadmapId() != null && tracking.getNodeId() != null) {
                done.computeIfAbsent(tracking.getRoadmapId(), key -> new HashSet<>()).add(tracking.getNodeId());
            }
        }
        return done;
    }

    public static RoadmapProgressResponse toProgress(List<Node> nodes, Collection<String> doneNodeIds) {
        List<Node> source = nodes == null ? List.of() : nodes;
        Set<String> nodeIds = new HashSet<>();
        for (Node node : source) {
            if (node != null && node.getNodeId() != null) {
                nodeIds.add(node.getNodeId());
            }
        }
        int done = (int) doneNodeIds.stream().filter(nodeIds::contains).count();
        return RoadmapProgressResponse.builder().done(done).total(nodeIds.size()).build();
    }

    static Instant latestChange(RoadMap roadmap) {
        Date updated = roadmap.getUpdatedDate();
        Instant fromDate = updated == null ? null : updated.toInstant();
        Instant fromRealtime = roadmap.getRealtimeMillis() == null ? null
                : Instant.ofEpochMilli(roadmap.getRealtimeMillis());
        if (fromDate == null) {
            return fromRealtime;
        }
        if (fromRealtime == null) {
            return fromDate;
        }
        return fromRealtime.isAfter(fromDate) ? fromRealtime : fromDate;
    }

    /** Builds the reduced graph. Node content, resources and any other field are deliberately not copied. */
    public static RoadmapPreviewResponse toPreview(List<Node> nodes, List<Edge> edges) {
        List<RoadmapPreviewResponse.PreviewNode> previewNodes = new ArrayList<>();
        if (nodes != null) {
            for (Node node : nodes) {
                if (node == null || node.getNodeId() == null) {
                    continue;
                }
                Map<String, Object> style = node.getStyle();
                Map<?, ?> position = asMap(style == null ? null : style.get("position"));
                Map<?, ?> measured = asMap(style == null ? null : style.get("measured"));
                previewNodes.add(RoadmapPreviewResponse.PreviewNode.builder()
                        .id(node.getNodeId())
                        .label(truncate(node.getLabel()))
                        .x(number(position, "x"))
                        .y(number(position, "y"))
                        .width(number(measured, "width"))
                        .height(number(measured, "height"))
                        .type(node.getNodeType())
                        .resourceCount(node.getResources() == null ? 0
                                : (int) node.getResources().stream().filter(Objects::nonNull).count())
                        .build());
            }
        }

        List<RoadmapPreviewResponse.PreviewEdge> previewEdges = new ArrayList<>();
        if (edges != null) {
            for (Edge edge : edges) {
                if (edge != null && edge.getSource() != null && edge.getTarget() != null) {
                    previewEdges.add(RoadmapPreviewResponse.PreviewEdge.builder()
                            .source(edge.getSource()).target(edge.getTarget()).build());
                }
            }
        }
        return RoadmapPreviewResponse.builder().nodes(previewNodes).edges(previewEdges).build();
    }

    private static Map<?, ?> asMap(Object value) {
        return value instanceof Map<?, ?> map ? map : null;
    }

    private static Double number(Map<?, ?> map, String key) {
        if (map == null) {
            return null;
        }
        Object value = map.get(key);
        if (value instanceof Number number) {
            double result = number.doubleValue();
            return Double.isFinite(result) ? result : null;
        }
        return null;
    }

    private static String truncate(String label) {
        if (label == null) {
            return "";
        }
        String trimmed = label.trim();
        return trimmed.length() > LABEL_MAX_LENGTH ? trimmed.substring(0, LABEL_MAX_LENGTH - 1) + "…" : trimmed;
    }
}
