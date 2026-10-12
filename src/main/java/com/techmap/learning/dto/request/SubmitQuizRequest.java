package com.techmap.learning.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * Request DTO for submitting a completed quiz attempt.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class SubmitQuizRequest {

  /**
   * List of answers submitted by the student.
   */
  @NotEmpty(message = "At least one answer must be submitted")
  @Valid
  List<AnswerSubmission> answers;
}


