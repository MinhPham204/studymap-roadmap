package com.techmap.learning.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class QuizResponse {

  String id;
  String title;
  String description;
  String teacherId;
  String roadmapId;
  Boolean visible;
  LocalDateTime startDate;
  LocalDateTime endDate;
  Integer durationMinutes;
  Integer passingScore;
  Integer maxAttempts;
  Integer questionCount;
  LocalDateTime createdAt;
  LocalDateTime updatedAt;
}
