package com.techmap.roadmap.dto.request.reaction;

import com.techmap.roadmap.enums.EReactionContent;
import jakarta.validation.constraints.NotNull;

public record CreateReactionRequest(
    @NotNull(message = "Reaction content must not be null") EReactionContent content) {
}