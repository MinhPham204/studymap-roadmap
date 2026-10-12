package com.techmap.roadmap.dto.request.roadmap;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class UpdateFocusedMinutesRequest {
  @NotNull
  @Min(0)
  Integer focusedMinutes;
}