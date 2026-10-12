package com.techmap.roadmap.dto.request.socket;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.RequiredArgsConstructor;

@Data
@AllArgsConstructor
@RequiredArgsConstructor
public class LeaveRoadmapRequest {
    String userId;
    String roadmapId;
}
