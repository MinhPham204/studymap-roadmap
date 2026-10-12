package com.techmap.roadmap.dto.request.roadmap;

import com.techmap.roadmap.enums.ENodeStatus;
import lombok.Data;

@Data
public class NodeTrackingUpdateRequest {
    private String nodeId;
    private ENodeStatus status;
}
