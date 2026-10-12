package com.techmap.roadmap.dto.response.roadmappermission;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RemoveRoadmapPermissionResponse {
    boolean removed;
}
