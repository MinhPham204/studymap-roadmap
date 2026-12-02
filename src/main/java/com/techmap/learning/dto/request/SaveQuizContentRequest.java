package com.techmap.learning.dto.request;

import com.techmap.learning.dto.validation.ValidSchedule;
import com.techmap.learning.enums.QuestionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;
import java.util.List;

/** Complete Quiz editor payload. The request is validated before any writes begin. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@ValidSchedule
public class SaveQuizContentRequest {
  @NotBlank @Size(max = 255)
  String title;
  @Size(max = 2000)
  String description;
  @Min(1)
  Integer durationMinutes;
  @Min(0) @Max(100)
  Integer passingScore;
  @Min(1)
  Integer maxAttempts;
  LocalDateTime startDate;
  LocalDateTime endDate;
  @NotNull @Size(max = 50) @Valid
  List<QuestionContent> questions;

  @Data
  @NoArgsConstructor
  @AllArgsConstructor
  @Builder
  @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class QuestionContent {
    String id;
    @NotBlank @Size(max = 5000)
    String questionText;
    @NotNull
    QuestionType questionType;
    @Min(1)
    Integer points;
    @Size(max = 10000)
    String codeSnippet;
    @Size(max = 500)
    String imageUrl;
    @Size(max = 2000)
    String explanation;
    @Size(max = 500)
    String correctAnswer;
    @NotNull @Valid
    List<OptionContent> options;
    Integer orderIndex;
  }

  @Data
  @NoArgsConstructor
  @AllArgsConstructor
  @Builder
  @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class OptionContent {
    String id;
    @Size(max = 500)
    String optionText;
    @Size(max = 500)
    String imageUrl;
    @NotNull
    Boolean isCorrect;
    Integer orderIndex;
  }
}
