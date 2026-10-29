package com.techmap.roadmap.dto.response.roadmap;

import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ENodeStatus;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class NodeTrackingResponse
{
    String nodeId;
    ENodeStatus trackingStatus;
    String allocationId;
    String roadmapVersionId;
}
