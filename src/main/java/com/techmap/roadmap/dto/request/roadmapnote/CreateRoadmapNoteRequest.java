package com.techmap.roadmap.dto.request.roadmapnote;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateRoadmapNoteRequest(
    @NotBlank(message = "Note content cannot be blank") @Size(max = 50000, message = "Note content cannot exceed 50,000 characters") String content) {
}
