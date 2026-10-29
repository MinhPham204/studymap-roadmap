package com.techmap.roadmap.dto.request.roadmap;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DuplicateRoadmapRequest(
        @NotBlank @Size(min = 3, max = 100) String name,
        @NotBlank String source) {
}
