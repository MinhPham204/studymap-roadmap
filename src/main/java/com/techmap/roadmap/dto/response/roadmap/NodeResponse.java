package com.techmap.roadmap.dto.response.roadmap;

import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.enums.ENodeType;
import com.techmap.roadmap.enums.ENodeStatus;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class NodeResponse {
    String nodeId;
    String label;
    String content;
    ENodeType nodeType;
    List<ResourceNode> resources;
    Map<String,Object> style;
    ENodeStatus trackingStatus;
}
