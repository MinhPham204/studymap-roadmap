package com.techmap.roadmap.dto.response.roadmap;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapTrackingProgressResponse {
    String roadmapId;
    List<NodeTrackingResponse> nodeTrackingStatus;
}

