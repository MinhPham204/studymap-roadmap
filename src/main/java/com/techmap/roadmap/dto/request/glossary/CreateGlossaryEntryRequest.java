package com.techmap.roadmap.dto.request.glossary;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateGlossaryEntryRequest(
    @NotBlank(message = "Term cannot be blank") @Size(max = 120, message = "Term cannot exceed 120 characters") String term,
    @NotBlank(message = "Definition cannot be blank") @Size(max = 4000, message = "Definition cannot exceed 4,000 characters") String definition) {
}
