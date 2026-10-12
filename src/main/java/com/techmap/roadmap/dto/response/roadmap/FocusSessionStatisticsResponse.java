package com.techmap.roadmap.dto.response.roadmap;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class FocusSessionStatisticsResponse {
  long totalSessions;
  long validSessions;
  long trashSessions;
  long reachedClaimSessions;
  int totalFocusedMinutes;
  int totalClaimTargetMinutes;
}
