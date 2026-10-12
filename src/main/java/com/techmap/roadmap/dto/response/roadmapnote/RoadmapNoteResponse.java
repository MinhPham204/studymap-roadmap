package com.techmap.roadmap.dto.response.roadmapnote;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.Date;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapNoteResponse {
  String id;
  String roadmapId;
  String userId;
  String content;
  Date createdDate;
  Date updatedDate;
}
