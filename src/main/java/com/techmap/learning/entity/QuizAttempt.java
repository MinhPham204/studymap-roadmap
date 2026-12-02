package com.techmap.learning.entity;

import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Mongo-backed quiz attempt document.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document(collection = "QuizAttempt")
@CompoundIndexes({
    @CompoundIndex(name = "idx_attempt_quiz_student", def = "{'quiz.id': 1, 'student_id': 1, 'deleted': 1}"),
    @CompoundIndex(name = "idx_attempt_quizid_student", def = "{'quiz_id': 1, 'student_id': 1, 'deleted': 1}"),
    @CompoundIndex(name = "idx_attempt_student", def = "{'student_id': 1, 'deleted': 1, 'started_at': -1}")
})
public class QuizAttempt extends BaseModel {

  @Field("quiz_id")
  String quizId;

  @Field("allocation_id")
  String allocationId;
  @Field("allocation_node_id") String allocationNodeId;
  @Field("effective_deadline_at") java.time.Instant effectiveDeadlineAt;
  Boolean late;

  @Field("roadmap_id")
  String roadmapId;

  @Field("roadmap_migration_id")
  String roadmapMigrationId;

  @Field("asset_id")
  String assetId;

  @Field("logical_activity_id")
  String logicalActivityId;

  @Field("placement_id")
  String placementId;

  @Field("active_attempt_scope_key")
  String activeAttemptScopeKey;

  @Field("redo_requirement_id")
  String redoRequirementId;

  @Field("content_snapshot_json")
  String contentSnapshotJson;

  @Field("roadmap_version_id")
  String roadmapVersionId;

  @Field("quiz")
  Quiz quiz;

  @Field("student_id")
  String studentId;

  @Field("student_name")
  String studentName;

  @Field("score")
  BigDecimal score;

  @Field("grading_status")
  String gradingStatus;

  @Field("grading_claimed_at")
  LocalDateTime gradingClaimedAt;

  @Field("passing_score_snapshot")
  Integer passingScoreSnapshot;

  @Field("credit_consumed")
  Boolean creditConsumed;

  @Field("completion_time_seconds")
  Integer completionTimeSeconds;

  @Field("attempt_number")
  Integer attemptNumber;

  @Field("is_passed")
  Boolean isPassed;

  @Field("started_at")
  LocalDateTime startedAt;

  @Field("submitted_at")
  LocalDateTime submittedAt;

  @Field("answers_submitted_at")
  LocalDateTime answersSubmittedAt;

  @Field("saved_answers_json")
  String savedAnswersJson;

  @Field("flagged_question_ids_json")
  String flaggedQuestionIdsJson;

  @Field("current_question_index")
  @Builder.Default
  Integer currentQuestionIndex = 0;

  @Field("answers")
  @Builder.Default
  @ToString.Exclude
  @EqualsAndHashCode.Exclude
  List<AttemptAnswer> answers = new ArrayList<>();

  public void setQuiz(Quiz quiz) {
    this.quiz = quiz;
    this.quizId = quiz != null ? quiz.getId() : null;
  }

  public void addAnswer(AttemptAnswer answer) {
    if (answer == null) {
      return;
    }
    answers.add(answer);
    answer.setAttempt(this);
  }

  public void removeAnswer(AttemptAnswer answer) {
    if (answer == null) {
      return;
    }
    answers.remove(answer);
    answer.setAttempt(null);
  }

  public String getFormattedCompletionTime() {
    if (completionTimeSeconds == null) {
      return null;
    }
    int minutes = completionTimeSeconds / 60;
    int seconds = completionTimeSeconds % 60;
    return String.format("%d:%02d", minutes, seconds);
  }
}
