package com.techmap.learning.dto.flashcard;

import com.techmap.learning.entity.FlashcardStudySession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;
import java.util.List;

public final class FlashcardDtos {
  private FlashcardDtos() {}

  public record DuplicateSetRequest(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 200) String title,
                                   @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 100) String requestId) {}

  @Data @Builder @NoArgsConstructor @AllArgsConstructor @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class CreateSetRequest {
    @NotBlank @Size(max = 255) String title;
    @Size(max = 2000) String description;
    String roadmapId;
    String nodeId;
    @Builder.Default Boolean visible = false;
    LocalDateTime startDate;
    LocalDateTime endDate;
  }

  @Data @Builder @NoArgsConstructor @AllArgsConstructor @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class UpdateSetRequest {
    @Size(max = 255) String title;
    @Size(max = 2000) String description;
    String roadmapId;
    String nodeId;
    LocalDateTime startDate;
    LocalDateTime endDate;
  }

  @Data @Builder @NoArgsConstructor @AllArgsConstructor @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class CardRequest {
    @NotBlank @Size(max = 4000) String frontContent;
    @NotBlank @Size(max = 4000) String backContent;
    @Size(max = 1000) String hint;
  }

  @Data @Builder @NoArgsConstructor @AllArgsConstructor @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class ReorderRequest {
    @NotNull List<String> cardIds;
  }

  @Data @Builder @NoArgsConstructor @AllArgsConstructor @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class RateCardRequest {
    @NotNull FlashcardStudySession.Rating rating;
    @NotNull Integer currentIndex;
  }

  @Data @Builder @NoArgsConstructor @AllArgsConstructor @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class SetResponse {
    String allocationId;
    String classId;
    String className;
    String id;
    String logicalActivityId;
    java.time.Instant effectiveStartAt;
    java.time.Instant effectiveDeadlineAt;
    String knowledgeCheckPublicationId;
    String title;
    String description;
    String teacherId;
    String roadmapId;
    String roadmapName;
    String nodeId;
    Boolean visible;
    LocalDateTime startDate;
    LocalDateTime endDate;
    LocalDateTime createdAt;
    LocalDateTime updatedAt;
    List<CardResponse> cards;
    int cardCount;
    SessionSummary progress;
  }

  @Data @Builder @NoArgsConstructor @AllArgsConstructor @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class CardResponse {
    String id;
    String frontContent;
    String backContent;
    String hint;
    Integer orderIndex;
  }

  @Data @Builder @NoArgsConstructor @AllArgsConstructor @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class SessionResponse {
    String allocationId;
    String id;
    String setId;
    String logicalActivityId;
    String classId;
    String roadmapId;
    java.time.Instant effectiveDeadlineAt;
    Boolean late;
    String studentId;
    FlashcardStudySession.Status status;
    Integer currentIndex;
    LocalDateTime startedAt;
    LocalDateTime completedAt;
    List<ProgressResponse> progress;
    SetResponse flashcardSet;
  }

  @Data @Builder @NoArgsConstructor @AllArgsConstructor @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class ProgressResponse {
    String cardId;
    FlashcardStudySession.Rating rating;
    Integer reviewCount;
    LocalDateTime lastReviewedAt;
  }

  @Data @Builder @NoArgsConstructor @AllArgsConstructor @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class SessionSummary {
    boolean started;
    boolean completed;
    int reviewedCards;
    int rememberedCards;
    String activeSessionId;
  }

  @Data @Builder @NoArgsConstructor @AllArgsConstructor @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class AnalyticsResponse {
    long totalSessions;
    long completedSessions;
    long uniqueStudents;
    long totalRatings;
    long rememberedRatings;
    long hardRatings;
    long notYetRatings;
    double rememberedRate;
  }

  @Data @Builder @NoArgsConstructor @AllArgsConstructor @FieldDefaults(level = AccessLevel.PRIVATE)
  public static class ImportResponse {
    int importedCount;
    int skippedCount;
    List<String> errors;
    SetResponse flashcardSet;
  }
}
