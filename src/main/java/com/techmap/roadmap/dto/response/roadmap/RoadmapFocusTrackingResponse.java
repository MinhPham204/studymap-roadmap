package com.techmap.roadmap.dto.response.roadmap;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.Date;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapFocusTrackingResponse {
  String id;
  String roadmapId;
  String userId;
  Integer claimTargetMinutes;
  Integer focusedMinutes;
  boolean claimReached;
  boolean trashSession;
  Date createdDate;
}
