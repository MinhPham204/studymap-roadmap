package com.techmap.learning.dto.request;

import jakarta.annotation.Nullable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * Request DTO for auto-saving quiz attempt progress.
 * Matches frontend auto-save payload.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AutoSaveAttemptRequest {

  List<AnswerPayload> answers;
  List<String> flaggedQuestionIds;

  @Data
  @NoArgsConstructor
  @AllArgsConstructor
  @Builder
  public static class AnswerPayload {
    String questionId;
    @Nullable
    String selectedOptionId;
    @Nullable
    List<String> selectedOptionIds;
    @Nullable
    String textAnswer;
  }
}


