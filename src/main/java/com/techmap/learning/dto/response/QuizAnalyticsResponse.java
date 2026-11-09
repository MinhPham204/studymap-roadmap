package com.techmap.learning.dto.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Score and question statistics of one quiz inside one scope (one class allocation, or self-study). It deliberately has
 * no pass/fail or pass-rate field: the pass threshold is not an agreed rule (D01 is OPEN).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QuizAnalyticsResponse {
  String quizId;
  String quizTitle;
  Scope scope;
  Rule rule;
  /** Students with at least one submitted attempt in this scope. */
  int studentCount;
  /** Submitted attempts in this scope (all attempts, not only the latest per student). */
  int submittedAttemptCount;
  /** Average of each student's latest submitted score; null when there is no student. */
  BigDecimal averageScore;
  List<StudentScore> students;
  List<QuestionStat> questions;
  List<AvailableScope> availableScopes;

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class Scope {
    /** Null for self-study attempts (no class allocation). */
    String allocationId;
    String classId;
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class Rule {
    String studentScore;
    String questionStats;
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class StudentScore {
    String studentId;
    String studentName;
    BigDecimal score;
    Integer attemptNumber;
    LocalDateTime submittedAt;
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class QuestionStat {
    String questionId;
    /** 1 unless the same question id appears with different content/answers in different attempts. */
    int variant;
    String questionText;
    String questionType;
    /** Submitted attempts that contained this question (the denominator). */
    int attempts;
    /** Attempts that left the question blank or answered it incorrectly. */
    int wrong;
    /** wrong / attempts in 0..1, null when attempts is 0. */
    Double wrongRate;
  }

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class AvailableScope {
    String allocationId;
    String classId;
    int submittedAttempts;
  }
}
