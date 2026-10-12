package com.techmap.learning.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * DTO representing a saved answer payload for auto-save/resume.
 * Matches frontend QuizAnswerPayload interface.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AnswerPayloadResponse {

  String questionId;
  String selectedOptionId;
  List<String> selectedOptionIds;
  String textAnswer;
}


