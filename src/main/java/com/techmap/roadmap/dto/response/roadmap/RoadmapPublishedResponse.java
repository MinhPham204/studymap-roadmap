package com.techmap.roadmap.dto.response.roadmap;

import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import lombok.Builder;

import java.time.Instant;
import java.util.List;

@Builder
public record RoadmapPublishedResponse(
        String roadmapId,
        String publishEventId,
        String checkpointId,
        long checkpointSequence,
        String name,
        String description,
        List<Node> nodes,
        List<Edge> edges,
        List<RoadmapActivityAttachment> attachments,
        List<com.techmap.roadmap.entity.RoadmapPublishEvent.Change> lastPublishChanges,
        List<com.techmap.roadmap.entity.RoadmapPublishedCurrent.PlacementResolution> placementResolutions,
        RoadmapCategoryResponse category,
        String publishedBy,
        Instant publishedAt) {
}
