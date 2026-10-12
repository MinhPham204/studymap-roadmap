package com.techmap.roadmap.dto.request.roadmap;

import lombok.AccessLevel;
import lombok.Builder;
import lombok.Data;
import lombok.experimental.FieldDefaults;

@Data
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class UpdateImageOfRoadmapDto {
    String imageUrl;
    String roadmapId;
}
