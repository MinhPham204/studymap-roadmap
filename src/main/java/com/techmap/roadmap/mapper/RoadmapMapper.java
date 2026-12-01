package com.techmap.roadmap.mapper;

import com.techmap.roadmap.dto.request.roadmap.CreateRoadMapRequest;
import com.techmap.roadmap.dto.request.roadmap.EdgeRequest;
import com.techmap.roadmap.dto.request.roadmap.NodeRequest;
import com.techmap.roadmap.dto.request.roadmap.UpdateContentOfRoadmapRequest;
import com.techmap.roadmap.dto.response.roadmap.RoadmapDetailResponse;
import com.techmap.roadmap.dto.response.roadmap.NodeResponse;
import com.techmap.roadmap.dto.response.roadmap.NodeTrackingResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapResponse;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.enums.ECreationSource;
import org.mapstruct.AfterMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import java.util.List;

@Mapper(componentModel = "spring", uses = { NodeMapper.class, EdgeMapper.class, RoadmapCategoryMapper.class })
public interface RoadmapMapper {
    RoadMap toRoadMap(CreateRoadMapRequest roadmapRequest);

    // @Mapping(target = "roadmapCategory", source = "category.name")
    @Mapping(target = "preview", ignore = true)
    @Mapping(target = "progress", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    @Mapping(target = "sources", ignore = true)
    RoadmapResponse toRoadmapResponse(RoadMap roadMapEntity);

    RoadmapDetailResponse toRoadmapDetailResponse(RoadMap roadMapEntity);

    List<NodeResponse> toNodeResponseList(List<Node> nodes);

    void updateRoadMap(@MappingTarget RoadMap roadMap, UpdateContentOfRoadmapRequest roadmapRequest);

    NodeTrackingResponse toNodeTrackingResponse(NodeProgressTracking nodeProgressTracking);

    @AfterMapping
    default void defaultCreationSource(@MappingTarget RoadmapResponse response) {
        if (response.getCreationSource() == null) {
            response.setCreationSource(ECreationSource.MANUAL);
        }
    }

    @AfterMapping
    default void defaultCreationSource(@MappingTarget RoadmapDetailResponse response) {
        if (response.getCreationSource() == null) {
            response.setCreationSource(ECreationSource.MANUAL);
        }
    }
}

@Mapper(componentModel = "spring")
interface NodeMapper {
    Node toNode(NodeRequest request);

    @Mapping(target = "trackingStatus", ignore = true)
    NodeResponse toNodeResponse(Node node);
}

@Mapper(componentModel = "spring")
interface EdgeMapper {
    Edge toEdge(EdgeRequest request);
}
