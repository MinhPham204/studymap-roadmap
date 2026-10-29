package com.techmap.classes;

import jakarta.validation.constraints.NotBlank;

public record PatchClassActivityPlacementRequest(@NotBlank String requestId,
        @NotBlank String expectedAssetId, @NotBlank String newAssetId) { }
