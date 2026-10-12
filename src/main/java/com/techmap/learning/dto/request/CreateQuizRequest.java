package com.techmap.learning.dto.request;

import com.techmap.learning.dto.validation.ValidSchedule;
import jakarta.validation.constraints.Min;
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

  @Min(value = 1, message = "Max attempts must be at least 1")
  Integer maxAttempts;
}
