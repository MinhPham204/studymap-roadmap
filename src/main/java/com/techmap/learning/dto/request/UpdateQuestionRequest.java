package com.techmap.learning.dto.request;

import com.techmap.learning.enums.QuestionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * DTO for updating a question. All fields are optional for partial updates.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class UpdateQuestionRequest {

  Boolean requiredBeforeSubmit;

  @Size(max = 5000, message = "Question text must not exceed 5000 characters")
  String questionText;

  QuestionType questionType;

  @Min(value = 1, message = "Points must be at least 1")
  Integer points;

  @Size(max = 10000, message = "Code snippet must not exceed 10000 characters")
  String codeSnippet;

  @Size(max = 500, message = "Image URL must not exceed 500 characters")
  String imageUrl;

  @Size(max = 2000, message = "Explanation must not exceed 2000 characters")
  String explanation;

  @Size(max = 500, message = "Correct answer must not exceed 500 characters")
  String correctAnswer;

  /**
   * When provided, replaces all existing options.
   * Required when changing to MULTIPLE_CHOICE or TRUE_FALSE type.
   */
  @Valid
  List<CreateOptionRequest> options;
}


