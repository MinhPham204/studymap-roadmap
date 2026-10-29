package com.techmap.learning.dto.request.assignment;

import jakarta.validation.constraints.AssertTrue;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class SubmitAssignmentRequest {

  String textContent;

  List<String> fileIds;

  String allocationId;

  @AssertTrue(message = "At least one of textContent or fileIds must be provided")
  public boolean isAtLeastOnePresent() {
    return (textContent != null && !textContent.isBlank())
        || (fileIds != null && fileIds.stream().anyMatch(fileId -> fileId != null && !fileId.isBlank()));
  }
}
