package com.techmap.roadmap.entity;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.Date;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapResource {
  String id;
  String fileId;
  String url;
  String title;
  String type;
  Date addedAt;
  String addedBy;
}
