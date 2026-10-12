package com.techmap.roadmap.dto.request.socket;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class MouseMoveSocketRequest {
    String roadmapId;
    String name;
    String userId;
    String x;
    String y;
}
