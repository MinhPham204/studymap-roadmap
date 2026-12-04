package com.techmap.learning.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

/**
 * Student-safe DTO for available quiz listing.
 * MUST NOT include isCorrect or answers.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class QuizAvailableResponse {

  String id;
  String title;
  String description;
  String teacherId;
  String roadmapId;
  @Builder.Default
  String roadmapName = "";
  Boolean visible;
  LocalDateTime startDate;
  LocalDateTime endDate;
  Integer questionCount;
  Integer durationMinutes;
  Integer passingScore;
  Integer maxAttempts;
  LocalDateTime createdAt;
  LocalDateTime updatedAt;
}
