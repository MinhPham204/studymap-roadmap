package com.techmap.learning.dto.request.assignment;

import com.techmap.learning.enums.EAssignmentType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Date;

public record CreateAssignmentRequest(
        @NotBlank(message = "Title cannot be blank") @Size(max = 255, message = "Title cannot exceed 255 characters") String title,

        String description,

        @NotNull(message = "Assignment type is required") EAssignmentType type,

        boolean visible,

        Date startDate,

        Date endDate,

        String allocationId,

        @Size(max = 2048, message = "Attachment URL cannot exceed 2048 characters") String fileUrl) {

    public CreateAssignmentRequest(String title, String description, EAssignmentType type, boolean visible, Date startDate, Date endDate) {
        this(title, description, type, visible, startDate, endDate, null, null);
    }

    public CreateAssignmentRequest(String title, String description, EAssignmentType type, boolean visible, Date startDate, Date endDate, String allocationId) {
        this(title, description, type, visible, startDate, endDate, allocationId, null);
    }
}

