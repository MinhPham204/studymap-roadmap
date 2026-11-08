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
    @CompoundIndex(name = "idx_flashcard_session_student", def = "{'student_id': 1, 'set_id': 1, 'status': 1}"),
    @CompoundIndex(name = "idx_flashcard_session_set", def = "{'set_id': 1, 'completed_at': -1}")
})
public class FlashcardStudySession extends BaseModel {

  public enum Status { IN_PROGRESS, COMPLETED }
  public enum Rating { NOT_YET, HARD, REMEMBERED }

  @Field("set_id")
  String setId;

  @Field("student_id")
  String studentId;

  @Field("allocation_id") String allocationId;
  @Field("class_id") String classId;
  @Field("roadmap_id") String roadmapId;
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
