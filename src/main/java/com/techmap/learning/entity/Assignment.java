package com.techmap.learning.entity;

import com.techmap.learning.enums.EAssignmentType;
import com.techmap.shared.entity.BaseDocument;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.util.Date;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "Assignment")
@FieldDefaults(level = AccessLevel.PRIVATE)
@CompoundIndexes({
    @CompoundIndex(name = "idx_assignment_roadmap_list", def = "{'roadmap_id': 1, 'is_deleted': 1, 'created_date': -1}"),
    @CompoundIndex(name = "idx_assignment_teacher_list", def = "{'teacher_id': 1, 'is_deleted': 1, 'created_date': -1}")
})
public class Assignment extends BaseDocument {

  @Indexed
  @Field("roadmap_id")
  String roadmapId;

  @Field("allocation_id")
  String allocationId;

  @Field("roadmap_version_id")
  String roadmapVersionId;

  @Field("teacher_id")
  String teacherId;

  String title;

  String description;

  EAssignmentType type;

  @Builder.Default
  boolean visible = false;

  @Field("library_listed")
  Boolean libraryListed;

  @Field("class_only")
  Boolean classOnly;

  @Field("start_date")
  Date startDate;

  @Field("end_date")
  Date endDate;

  @Field("file_url")
  String fileUrl;
}

