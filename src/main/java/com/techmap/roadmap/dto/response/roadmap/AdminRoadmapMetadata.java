package com.techmap.roadmap.dto.response.roadmap;

import java.time.Instant;

public record AdminRoadmapMetadata(
        String roadmapId,
        String ownerId,
        String name,
        String visibility,
        boolean hasDraft,
        boolean hasPublished,
        Instant updatedAt,
        int draftResourceCount,
        int publishedResourceCount) {}
