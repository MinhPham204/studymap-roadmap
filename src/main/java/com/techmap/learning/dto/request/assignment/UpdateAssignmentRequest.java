package com.techmap.learning.dto.request.assignment;

import jakarta.validation.constraints.Size;

import java.util.Date;

public record UpdateAssignmentRequest(
                @Size(max = 255, message = "Title cannot exceed 255 characters") String title,

                String description,

                Boolean visible,

                Date startDate,

                Date endDate) {
}

