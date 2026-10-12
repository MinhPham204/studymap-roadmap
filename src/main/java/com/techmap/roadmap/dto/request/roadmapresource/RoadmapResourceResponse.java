package com.techmap.roadmap.dto.request.roadmapresource;

import java.util.Date;

public record RoadmapResourceResponse(
        String id,
        String fileId,
        String url,
        String title,
        String type,
        Date addedAt,
        String addedBy) {
}
