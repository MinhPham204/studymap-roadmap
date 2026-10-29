package com.techmap.roadmap.dto.response.roadmap;

import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapVersionResponse {
    String roadmapId;
    String roadmapVersionId;
    long versionNumber;
    String checkpointId;
    long checkpointSequence;
    String name;
    String description;
    List<Node> nodes;
    List<Edge> edges;
    RoadmapCategoryResponse category;
    String publishedBy;
    Instant publishedAt;
}
