package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.request.roadmapcategory.CreateRoadmapCategoryRequest;
import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;

import java.util.List;

public interface IRoadmapCategoryService {
    List<RoadmapCategoryResponse> getAllRoadmapCategory(String categoryName);

    Boolean createRoadmapCategory(CreateRoadmapCategoryRequest request, String actor);

    RoadmapCategoryResponse updateRoadmapCategory(String roadmapCategoryId, CreateRoadmapCategoryRequest request, String actor);

    Boolean deleteRoadmapCategory(String roadmapCategoryId, String actor);

    RoadmapCategoryResponse findRoadmapCategoryById(String roadmapCategoryId);
}
