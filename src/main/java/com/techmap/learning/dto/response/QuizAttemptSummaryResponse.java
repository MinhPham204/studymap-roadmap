package com.techmap.learning.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Summary response DTO for a quiz attempt (used in lists).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class QuizAttemptSummaryResponse {

  com.techmap.learning.entity.LearningScope scope;
  Boolean late;
  java.time.Instant effectiveDeadline;

  String id;
  String studentId;
  String studentName;
  String quizId;
  String allocationId;
  String roadmapVersionId;
  String logicalActivityId;
  String placementId;
  String quizTitle;
  BigDecimal score;
  String completionTime; // Formatted: "8:30"
  Integer attemptNumber;
  Boolean isPassed;
  LocalDateTime startedAt;
  LocalDateTime submittedAt;
}


