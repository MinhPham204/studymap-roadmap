package com.techmap.learning.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;
import java.util.Map;

/**
 * Full quiz attempt status DTO matching frontend QuizAttemptStatus interface.
 * Returned when starting or resuming a quiz attempt.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class QuizAttemptStatusResponse {

  String attemptId;
  Integer attemptNumber;
  String attemptStatus; // "IN_PROGRESS", "SUBMITTED", "EXPIRED"
  String gradingStatus;
  Integer passingScore;
  String allocationId;
  String roadmapVersionId;
  String logicalActivityId;
  String placementId;

  QuizAvailableResponse quiz;
  List<QuestionAttemptResponse> questions;
  Integer currentQuestionIndex;

  Map<String, AnswerPayloadResponse> answers; // questionId -> answer
  List<String> flaggedQuestionIds;

  String startTime;
  Long timeRemaining; // in seconds
}


