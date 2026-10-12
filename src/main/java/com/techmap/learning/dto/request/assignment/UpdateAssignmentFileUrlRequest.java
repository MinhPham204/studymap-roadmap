package com.techmap.learning.dto.request.assignment;

import jakarta.validation.constraints.NotBlank;

public record UpdateAssignmentFileUrlRequest(
        @NotBlank(message = "File URL cannot be blank") String fileUrl) {
}

