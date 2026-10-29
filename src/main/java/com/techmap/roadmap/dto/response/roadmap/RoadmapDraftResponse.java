package com.techmap.roadmap.dto.response.roadmap;

import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ECreationSource;
import com.techmap.roadmap.enums.ERoadMapPermission;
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
public class RoadmapDraftResponse {
    String id;
    String roadmapId;
    String name;
    String description;
    List<Node> nodes;
    List<Edge> edges;
    List<RoadmapActivityAttachment> attachments;
    RoadmapCategoryResponse category;
    String ownerId;
    String imageUrl;
    EAccessStatusRoadmap scope;
    ECreationSource creationSource;
    ERoadMapPermission permission;
    String baseRoadmapVersionId;
    String basePublishEventId;
    String latestRoadmapVersionId;
    String checkpointId;
    long checkpointSequence;
    Instant updatedAt;
}
