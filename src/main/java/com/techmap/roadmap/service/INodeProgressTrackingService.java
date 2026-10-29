package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.request.roadmap.NodeTrackingUpdateRequest;
import com.techmap.roadmap.dto.response.roadmap.NodeTrackingResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapTrackingProgressResponse;
import com.techmap.roadmap.entity.NodeProgressTracking;

public interface INodeProgressTrackingService {

    RoadmapTrackingProgressResponse getTracking(String roadmapId, String userId);
    RoadmapTrackingProgressResponse getTracking(String roadmapId, String userId, String allocationId);
    RoadmapTrackingProgressResponse getTrackingVersion(String roadmapId, String userId, String allocationId, String roadmapVersionId);
    NodeTrackingResponse getStatusOfANode(String roadmapId, String userId, String nodeId);
    NodeTrackingResponse getStatusOfANode(String roadmapId, String userId, String nodeId, String allocationId);
    boolean updateTracking(String roadmapId, String userId, NodeTrackingUpdateRequest request);

    boolean resetTracking(String roadmapId, String userId);
    boolean resetTracking(String roadmapId, String userId, String allocationId);

    boolean markAllDone(String roadmapId, String userId);
}
