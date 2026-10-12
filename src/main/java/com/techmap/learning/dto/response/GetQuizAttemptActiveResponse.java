package com.techmap.learning.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.techmap.learning.dto.response.enums.EStatusTakeQuiz;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

/**
 * Response for GET /api/v1/quiz-attempts/active?quizId=...
 * Matches frontend GetQuizAttemptResponse interface.
 * mode: "RESUME" if an in-progress attempt exists, "NEW" otherwise.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class GetQuizAttemptActiveResponse {

  EStatusTakeQuiz mode; // "RESUME" or "NEW"

  @JsonProperty("QuizAttemptStatus")
  QuizAttemptStatusResponse quizAttemptStatus;
}


