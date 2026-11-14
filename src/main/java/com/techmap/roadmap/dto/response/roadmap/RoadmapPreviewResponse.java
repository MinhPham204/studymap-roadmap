package com.techmap.roadmap.dto.response.roadmap;

import com.techmap.roadmap.enums.ENodeType;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * Reduced graph used by roadmap lists to draw a thumbnail. It never carries node content,
 * resources or learning activities.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapPreviewResponse {
    List<PreviewNode> nodes;
    List<PreviewEdge> edges;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class PreviewNode {
        String id;
        String label;
        /** Null when the stored node has no usable position. */
        Double x;
        Double y;
        Double width;
        Double height;
        /** TOPIC_NODE for a learning topic, NO_TOPIC_NODE for title/start/end nodes; null when unknown. */
        ENodeType type;
        /** Number of learning resources attached to the node (count only, no resource data). */
        int resourceCount;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @FieldDefaults(level = AccessLevel.PRIVATE)
    public static class PreviewEdge {
        String source;
        String target;
    }
}
