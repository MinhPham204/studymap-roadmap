package com.techmap.roadmap.entity;

import com.techmap.shared.entity.BaseDocument;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.mapping.Document;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "RoadmapFocusTracking")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapFocusTracking extends BaseDocument {
  String userId;
  String roadmapId;

  // Minutes the user sets as the target for this focus session.
  @Builder.Default
  Integer claimTargetMinutes = 0;

  // Minutes the user actually focused in this session.
  @Builder.Default
  Integer focusedMinutes = 0;
}
