package com.techmap.roadmap.dto.request.roadmap;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record DetachDraftQuizRequest(@NotBlank String expectedAssetId,
                                     @NotBlank String expectedNodeId,
                                     @NotBlank String expectedCheckpointId,
                                     @Min(0) long expectedCheckpointSequence) { }
