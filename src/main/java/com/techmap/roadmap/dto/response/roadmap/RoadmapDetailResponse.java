package com.techmap.roadmap.dto.response.roadmap;

import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ECreationSource;
import com.techmap.roadmap.enums.ERoadMapPermission;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapDetailResponse {
    String id;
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
    boolean isStarred;
}
