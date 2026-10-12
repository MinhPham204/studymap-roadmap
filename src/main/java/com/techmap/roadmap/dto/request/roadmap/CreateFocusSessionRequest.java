package com.techmap.roadmap.dto.request.roadmap;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class CreateFocusSessionRequest {
  @NotNull
  @Min(0)
  Integer claimTargetMinutes;
}
