package com.techmap.learning.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

/**
 * DTO for creating an option within a question.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CreateOptionRequest {

  @NotBlank(message = "Option text is required")
  String optionText;

  @jakarta.validation.constraints.Size(max = 500, message = "Image URL must not exceed 500 characters")
  String imageUrl;

  @NotNull(message = "isCorrect flag is required")
  Boolean isCorrect;

  Integer orderIndex;
}


