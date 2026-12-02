package com.techmap.learning.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

/**
 * Response DTO for an individual answer within a quiz attempt.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AttemptAnswerResponse {

  String id;
  String questionId;
  String questionText; // Denormalized for display
  String questionImageUrl;
  String userAnswer; // Option text or text answer
  String userAnswerImageUrl;
  String selectedOptionId; // For multiple-choice questions
  Boolean isCorrect;
  String correctAnswer; // Only included in review mode
  String correctAnswerImageUrl;
  String explanation; // Question explanation (review mode)
  Integer maxPoints;
  java.math.BigDecimal earnedPoints;
  String aiFeedback;
  String answerStatus;
}


