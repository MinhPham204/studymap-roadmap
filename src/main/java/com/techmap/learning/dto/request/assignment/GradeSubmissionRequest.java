package com.techmap.learning.dto.request.assignment;

import jakarta.validation.constraints.NotNull;

public record GradeSubmissionRequest(
        @NotNull(message = "Grade is required") Integer grade,

        String feedback) {
}

