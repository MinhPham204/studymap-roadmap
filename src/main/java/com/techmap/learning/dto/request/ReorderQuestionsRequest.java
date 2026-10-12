package com.techmap.learning.dto.request;

import jakarta.validation.constraints.NotEmpty;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * DTO for reordering questions within a quiz.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ReorderQuestionsRequest {

  /**
   * Ordered list of question IDs.
   * The orderIndex will be assigned based on position in this list (1-based).
   */
  @NotEmpty(message = "Question IDs list cannot be empty")
  List<String> questionIds;
}


