package com.techmap.learning.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DuplicateContentRequest(@NotBlank @Size(min = 1, max = 200) String title,
                                      @NotBlank @Size(max = 100) String requestId) {}
