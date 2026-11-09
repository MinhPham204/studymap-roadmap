package com.techmap.roadmap.dto.response.roadmapcategory;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapCategoryResponse {
    String id;
    String name;
    String description;
    String groupId;
    String groupName;
}
