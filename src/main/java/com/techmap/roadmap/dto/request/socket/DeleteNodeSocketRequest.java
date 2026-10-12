package com.techmap.roadmap.dto.request.socket;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class DeleteNodeSocketRequest {
    String roadmapId;
    String nodeId;
}
