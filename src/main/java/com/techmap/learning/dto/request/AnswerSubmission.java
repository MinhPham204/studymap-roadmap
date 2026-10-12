package com.techmap.learning.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

/**
 * Represents a single answer submission for a question.
 * Supports both multiple-choice (selectedOptionId) and short-answer
 * (textAnswer) questions.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AnswerSubmission {

  /**
   * The ID of the question being answered.
   */
  @NotBlank(message = "Question ID is required")
  String questionId;

  /**
   * The ID of the selected option (for multiple-choice questions).
   * Null for short-answer questions.
   */
  String selectedOptionId;

  /**
   * The text answer (for short-answer questions).
   * Null for multiple-choice questions.
   */
  String textAnswer;
}


