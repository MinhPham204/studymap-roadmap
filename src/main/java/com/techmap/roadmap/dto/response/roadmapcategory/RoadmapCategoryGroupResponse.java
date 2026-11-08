package com.techmap.roadmap.dto.response.roadmapcategory;

import lombok.Builder;

@Builder
public record RoadmapCategoryGroupResponse(String id, String name, long categoryCount) {}
