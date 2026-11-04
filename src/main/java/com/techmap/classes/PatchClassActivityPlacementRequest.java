package com.techmap.classes;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record PatchClassActivityPlacementRequest(@NotBlank String requestId,
        @NotBlank String expectedAssetId, @NotBlank String newAssetId,
        @NotNull Instant expectedUpdatedAt) { }
