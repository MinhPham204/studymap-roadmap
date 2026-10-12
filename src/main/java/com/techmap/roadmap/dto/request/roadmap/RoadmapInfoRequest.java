package com.techmap.roadmap.dto.request.roadmap;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapInfoRequest {
    String name;
    String description;
    String roadmapCategoryId;
}
