package com.techmap.roadmap.dto.response.roadmap;

import java.util.List;

public record PlacementImpactResponse(String placementId, String allocationId, String classId,
        String assetType, String assetId, String logicalActivityId, String removedNodeId,
        List<NodeChoice> availableNodes) {
    public record NodeChoice(String nodeId, String label) { }
}
