package com.techmap.learning.dto.request;

import com.techmap.learning.enums.QuestionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * DTO for creating a question within a quiz.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CreateQuestionRequest {

  @Builder.Default
  Boolean requiredBeforeSubmit = false;

  @NotBlank(message = "Question text is required")
  @Size(max = 5000, message = "Question text must not exceed 5000 characters")
  String questionText;

  @NotNull(message = "Question type is required")
  QuestionType questionType;

  @Min(value = 1, message = "Points must be at least 1")
  @Builder.Default
  Integer points = 1;

  @Size(max = 10000, message = "Code snippet must not exceed 10000 characters")
  String codeSnippet;

  @Size(max = 500, message = "Image URL must not exceed 500 characters")
  String imageUrl;

  @Size(max = 2000, message = "Explanation must not exceed 2000 characters")
  String explanation;

  /**
   * Required for SHORT_ANSWER questions.
   * For MULTIPLE_CHOICE and TRUE_FALSE, correct answer is determined by options.
   */
  @Size(max = 500, message = "Correct answer must not exceed 500 characters")
  String correctAnswer;

  /**
   * Required for MULTIPLE_CHOICE (2-6 options) and TRUE_FALSE (exactly 2
   * options).
   * Not used for SHORT_ANSWER questions.
   */
  @Valid
  List<CreateOptionRequest> options;
}


