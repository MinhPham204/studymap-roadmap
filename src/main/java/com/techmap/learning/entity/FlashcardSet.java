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
@Document(collection = "FlashcardSet")
@CompoundIndexes({
    @CompoundIndex(name = "idx_flashcard_teacher", def = "{'teacher_id': 1, 'deleted': 1, 'created_at': -1}"),
    @CompoundIndex(name = "idx_flashcard_roadmap", def = "{'roadmap_id': 1, 'visible': 1, 'deleted': 1}")
})
public class FlashcardSet extends BaseModel {
  @Field("knowledge_check_publication_id")
  String knowledgeCheckPublicationId;
  @Field("knowledge_check_required")
  Boolean knowledgeCheckRequired;

  @Field("title")
  String title;

  @Field("description")
  String description;

  @Field("teacher_id")
  String teacherId;

  @Field("roadmap_id")
  String roadmapId;

  @Field("node_id")
  String nodeId;

  @Field("visible")
  @Builder.Default
  Boolean visible = false;

  @Field("library_listed")
  Boolean libraryListed;

  @Field("start_date")
  LocalDateTime startDate;

  @Field("end_date")
  LocalDateTime endDate;

  @Field("cards")
  @Builder.Default
  List<Card> cards = new ArrayList<>();

  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class Card {
    String id;
    String frontContent;
    String backContent;
    String hint;
    Integer orderIndex;
  }
}
