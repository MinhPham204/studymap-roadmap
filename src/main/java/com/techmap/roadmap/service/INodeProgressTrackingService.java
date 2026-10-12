package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.request.roadmap.NodeTrackingUpdateRequest;
import com.techmap.roadmap.dto.response.roadmap.NodeTrackingResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapTrackingProgressResponse;
import com.techmap.roadmap.entity.NodeProgressTracking;

public interface INodeProgressTrackingService {

    RoadmapTrackingProgressResponse getTracking(String roadmapId, String userId);
    NodeTrackingResponse getStatusOfANode(String roadmapId, String userId, String nodeId);
    boolean updateTracking(String roadmapId, String userId, NodeTrackingUpdateRequest request);

    boolean resetTracking(String roadmapId, String userId);

    boolean markAllDone(String roadmapId, String userId);
}
