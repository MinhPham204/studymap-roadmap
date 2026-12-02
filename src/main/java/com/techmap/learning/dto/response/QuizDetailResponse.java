package com.techmap.learning.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.techmap.learning.dto.response.enums.EStatusTakeQuiz;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

/**
 * DTO for quiz detail view.
 * Used for teacher view to see quiz content.
 * Questions are fetched separately via /api/v1/quizzes/{quizId}/questions
 * endpoint.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class QuizDetailResponse {

  String id;
  String knowledgeCheckPublicationId;
  String title;
  String description;
  String teacherId;
  String roadmapId;
  @Builder.Default
  String roadmapName = "";
  String nodeId;
  String teacherName;
  Boolean visible;
  LocalDateTime startDate;
  LocalDateTime endDate;
  Integer durationMinutes;
  Integer passingScore;
  Integer maxAttempts;
  LocalDateTime createdAt;
  LocalDateTime updatedAt;
  Integer questionCount;
  EStatusTakeQuiz statusTakeQuiz;
  QuizUserStatusResponse userStatus;
}
