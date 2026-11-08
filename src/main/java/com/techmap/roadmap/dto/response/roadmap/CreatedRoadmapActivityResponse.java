package com.techmap.roadmap.dto.response.roadmap;

public record CreatedRoadmapActivityResponse(String assetType, String assetId, String title,
        String createdAt, RoadmapDraftResponse draft) {
}
