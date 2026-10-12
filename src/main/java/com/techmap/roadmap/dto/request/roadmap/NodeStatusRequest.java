package com.techmap.roadmap.dto.request.roadmap;

import com.techmap.roadmap.enums.ENodeStatus;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class NodeStatusRequest {
    String nodeId;
    ENodeStatus status;
}
