package com.techmap.roadmap.dto.response.roadmap;

import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadmapCategory;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ECreationSource;
import com.techmap.roadmap.enums.ERoadMapPermission;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapResponse {
    String id;
    String classId;
    String className;
    String allocationId;
    Boolean publishedAvailable;
    String name;
    String description;
    List<NodeResponse> nodes;
    List<Edge> edges;
    EAccessStatusRoadmap scope;
    RoadmapCategoryResponse category;
    String ownerId;
    String imageUrl;
    ECreationSource creationSource;
    ERoadMapPermission permission;
    int totalStar;
    boolean hasPublished;
    /** Optional list fields; null when the viewer has no source for them. */
    RoadmapPreviewResponse preview;
    RoadmapProgressResponse progress;
    Instant updatedAt;
    /** Set only by the shared list: every class assignment and direct share that reaches this roadmap. */
    List<RoadmapSourceResponse> sources;
}
