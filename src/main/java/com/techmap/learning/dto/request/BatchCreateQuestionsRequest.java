package com.techmap.learning.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * DTO for batch creating multiple questions in a quiz.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class BatchCreateQuestionsRequest {

  /**
   * List of questions to create. Maximum 50 questions per batch.
   */
  @NotEmpty(message = "Questions list cannot be empty")
  @Size(max = 50, message = "Cannot create more than 50 questions in a single batch")
  @Valid
  List<CreateQuestionRequest> questions;
}


