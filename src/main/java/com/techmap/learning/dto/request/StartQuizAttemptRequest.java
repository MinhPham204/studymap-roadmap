package com.techmap.learning.dto.request;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

/**
 * Request DTO for starting a new quiz attempt.
 * The studentId and studentName are typically extracted from the JWT token.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class StartQuizAttemptRequest {

  /**
   * Optional student name for display purposes.
   * If not provided, will be extracted from JWT claims.
   */
  String studentName;
}


