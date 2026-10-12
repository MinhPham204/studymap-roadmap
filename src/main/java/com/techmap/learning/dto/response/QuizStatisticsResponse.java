package com.techmap.learning.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

/**
 * Response DTO for quiz performance statistics (teacher view).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class QuizStatisticsResponse {

  /**
   * The quiz ID.
   */
  String quizId;

  /**
   * The quiz title.
   */
  String quizTitle;

  /**
   * Total number of attempts (including in-progress).
   */
  Integer totalAttempts;

  /**
   * Total number of submitted attempts.
   */
  Integer submittedAttempts;

  /**
   * Number of unique students who attempted.
   */
  Integer uniqueStudents;

  /**
   * Number of passed attempts.
   */
  Integer passCount;

  /**
   * Number of failed attempts.
   */
  Integer failCount;

  /**
   * Pass rate as percentage (0-100).
   */
  BigDecimal passRate;

  /**
   * Average score across all submitted attempts.
   */
  BigDecimal averageScore;

  /**
   * Average completion time in seconds.
   */
  Integer averageCompletionTimeSeconds;

  /**
   * Average completion time formatted as "mm:ss".
   */
  String averageCompletionTime;

  /**
   * Highest score achieved.
   */
  BigDecimal highestScore;

  /**
   * Lowest score achieved.
   */
  BigDecimal lowestScore;
}


