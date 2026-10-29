package com.techmap.learning.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.techmap.learning.enums.QuestionType;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * Student-safe question DTO for quiz attempts.
 * MUST NOT include correctAnswer, explanation, or isCorrect on options.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class QuestionAttemptResponse {

  Boolean requiredBeforeSubmit;

  String id;
  String questionText;
  QuestionType questionType;
  Integer orderIndex;
  String codeSnippet;
  String imageUrl;
  Integer points;
  List<OptionAttemptResponse> options;
}


