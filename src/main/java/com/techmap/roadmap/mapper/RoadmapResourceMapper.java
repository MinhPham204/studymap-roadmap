package com.techmap.roadmap.mapper;

import com.techmap.roadmap.dto.request.roadmapresource.RoadmapResourceResponse;
import com.techmap.roadmap.entity.RoadmapResource;
import org.mapstruct.Mapper;

import java.util.List;

@Mapper(componentModel = "spring")
public interface RoadmapResourceMapper {
  RoadmapResourceResponse toResponse(RoadmapResource resource);

  List<RoadmapResourceResponse> toResponseList(List<RoadmapResource> resources);
}
