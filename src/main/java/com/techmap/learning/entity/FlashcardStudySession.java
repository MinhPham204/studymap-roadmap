package com.techmap.learning.entity;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document(collection = "FlashcardStudySession")
@CompoundIndexes({
    @CompoundIndex(name = "idx_flashcard_active_allocation_position", def = "{'allocation_id':1,'logical_activity_id':1,'set_id':1,'student_id':1}", unique = true,
        partialFilter = "{'allocation_id':{'$type':'string'},'logical_activity_id':{'$type':'string'},'status':'IN_PROGRESS','deleted':false}"),
    @CompoundIndex(name = "idx_flashcard_session_student", def = "{'student_id': 1, 'set_id': 1, 'status': 1}"),
    @CompoundIndex(name = "idx_flashcard_session_set", def = "{'set_id': 1, 'completed_at': -1}")
})
public class FlashcardStudySession extends BaseModel {

  public enum Status { IN_PROGRESS, COMPLETED }
  public enum Rating { NOT_YET, HARD, REMEMBERED }

  @Field("set_id")
  String setId;

  @Field("allocation_id") String allocationId;
  @Field("logical_activity_id") String logicalActivityId;
  @Field("class_id") String classId;
  @Field("roadmap_id") String roadmapId;
  @Field("node_id") String nodeId;
  @Field("content_snapshot") FlashcardSet contentSnapshot;
  @Field("effective_deadline_at") java.time.Instant effectiveDeadlineAt;
  Boolean late;

  @Field("student_id")
  String studentId;

  @Field("roadmap_name") String roadmapName;
  @Field("set_snapshot") FlashcardSet setSnapshot;

  @Field("status")
  @Builder.Default
  Status status = Status.IN_PROGRESS;

  @Field("current_index")
  @Builder.Default
  Integer currentIndex = 0;

  @Field("started_at")
  LocalDateTime startedAt;

  @Field("completed_at")
  LocalDateTime completedAt;

  @Field("progress")
  @Builder.Default
  List<CardProgress> progress = new ArrayList<>();

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class CardProgress {
    String cardId;
    Rating rating;
    Integer reviewCount;
    LocalDateTime lastReviewedAt;
  }
}
