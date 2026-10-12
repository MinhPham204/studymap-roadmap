package com.techmap.roadmap.dto.response.glossary;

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
public class GlossaryEntryResponse {
  String id;
  String roadmapId;
  String term;
  String definition;
  String createdBy;
  Date createdDate;
  Date updatedDate;
}
