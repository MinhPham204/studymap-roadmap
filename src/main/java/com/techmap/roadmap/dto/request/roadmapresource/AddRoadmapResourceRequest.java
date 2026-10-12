package com.techmap.roadmap.dto.request.roadmapresource;

import jakarta.validation.constraints.NotBlank;

public record AddRoadmapResourceRequest(
    @NotBlank String url,
    String title,
    String type,
    String fileId) {
}
