package com.techmap.learning.dto.request;

import com.techmap.learning.dto.validation.ValidSchedule;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@ValidSchedule
public class CreateQuizRequest {

  /** Backward-compatible constructor used by existing internal callers. */
  public CreateQuizRequest(String title, String description, String roadmapId, String nodeId, Boolean visible,
      LocalDateTime startDate, LocalDateTime endDate, Integer durationMinutes, Integer maxAttempts) {
    this(title, description, roadmapId, nodeId, visible, startDate, endDate, durationMinutes, null, maxAttempts);
  }

  @NotBlank(message = "Quiz title is required")
  @Size(max = 255, message = "Title must not exceed 255 characters")
  String title;

  @Size(max = 2000, message = "Description must not exceed 2000 characters")
  String description;

  String roadmapId;

  String nodeId;

  @Builder.Default
  Boolean visible = false;

  LocalDateTime startDate;

  LocalDateTime endDate;

  @Min(value = 1, message = "Duration must be at least 1 minute")
  Integer durationMinutes;

  @Min(value = 0, message = "Passing score must be between 0 and 100")
  @Max(value = 100, message = "Passing score must be between 0 and 100")
  Integer passingScore;

  @Min(value = 1, message = "Max attempts must be at least 1")
  Integer maxAttempts;
}
