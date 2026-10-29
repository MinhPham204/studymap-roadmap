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
 * DTO for question details in quiz detail responses.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class QuestionResponse {

  Boolean requiredBeforeSubmit;

  String id;
  String questionText;
  QuestionType questionType;
  Integer points;
  Integer orderIndex;
  String codeSnippet;
  String imageUrl;
  String explanation;
  String correctAnswer;
  List<OptionResponse> options;
}


