package com.techmap.roadmap.repository.impl;

import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.repository.BaseRepository;

import java.util.Collection;
import java.util.List;

public interface RoadmapUserNodeStatusRepository extends BaseRepository<NodeProgressTracking,String> {
    boolean existsNodeProgressTrackingByUserIdAndRoadmapId(String userId, String roadmapId);
    boolean existsNodeProgressTrackingByUserIdAndRoadmapIdAndAllocationIdIsNull(String userId, String roadmapId);
    List<NodeProgressTracking> findAllByUserIdAndRoadmapId(String userId, String roadmapId);
    List<NodeProgressTracking> findAllByUserIdAndRoadmapIdAndAllocationIdIsNull(String userId, String roadmapId);
    List<NodeProgressTracking> findAllByUserIdAndRoadmapIdInAndAllocationIdIsNull(String userId, Collection<String> roadmapIds);
    NodeProgressTracking findByUserIdAndNodeIdAndRoadmapId(String userId, String nodeId, String roadmapId);
    NodeProgressTracking findByUserIdAndRoadmapIdAndNodeId(String userId, String roadmapId, String nodeId);
    NodeProgressTracking findByUserIdAndRoadmapIdAndNodeIdAndAllocationIdIsNull(String userId, String roadmapId, String nodeId);
    List<NodeProgressTracking> findAllByUserIdAndRoadmapIdAndAllocationId(String userId, String roadmapId, String allocationId);
    List<NodeProgressTracking> findAllByUserIdAndRoadmapIdAndAllocationIdAndRoadmapVersionId(String userId, String roadmapId, String allocationId, String roadmapVersionId);
    NodeProgressTracking findByUserIdAndRoadmapIdAndNodeIdAndAllocationId(String userId, String roadmapId, String nodeId, String allocationId);
    NodeProgressTracking findByUserIdAndRoadmapIdAndNodeIdAndAllocationIdAndRoadmapVersionId(String userId, String roadmapId, String nodeId, String allocationId, String roadmapVersionId);
}
