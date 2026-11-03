package com.techmap.roadmap.dto.response.roadmap;

public record RoadmapAttachmentConflictResponse(String logicalActivityId, String assetType,
        String draftAssetId, String publishedAssetId, String nodeId, String scope) { }
