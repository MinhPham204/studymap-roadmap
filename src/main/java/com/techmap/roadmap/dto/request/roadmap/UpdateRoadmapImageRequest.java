package com.techmap.roadmap.dto.request.roadmap;

import jakarta.validation.constraints.NotBlank;

public record UpdateRoadmapImageRequest(
    @NotBlank String imageUrl) {
}
