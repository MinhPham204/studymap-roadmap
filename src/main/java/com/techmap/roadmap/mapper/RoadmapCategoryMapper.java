package com.techmap.roadmap.mapper;

import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import com.techmap.roadmap.entity.RoadmapCategory;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface RoadmapCategoryMapper {
    RoadmapCategoryResponse toRoadmapCategoryResponse(RoadmapCategory roadmapCategory);
}
