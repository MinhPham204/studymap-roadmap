package com.techmap.learning.entity;

import com.techmap.learning.enums.ESubmissionStatus;
import com.techmap.shared.entity.BaseDocument;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "AssignmentSubmission")
@FieldDefaults(level = AccessLevel.PRIVATE)
@CompoundIndexes({
    @CompoundIndex(name = "idx_submission_assignment_student_unique", def = "{'assignment_id': 1, 'student_id': 1}", unique = true),
    @CompoundIndex(name = "idx_submission_assignment_list", def = "{'assignment_id': 1, 'is_deleted': 1, 'submitted_at': -1}")
})
public class AssignmentSubmission extends BaseDocument {

  LearningScope scope;
  Boolean late;
  java.time.Instant effectiveDeadline;

  @Indexed
  @Field("assignment_id")
  String assignmentId;

  @Field("roadmap_id")
  String roadmapId;

  @Field("student_id")
  String studentId;

  @Field("student_name")
  String studentName;

  @Field("text_content")
  String textContent;

  @Builder.Default
  @Field("file_ids")
  List<String> fileIds = new ArrayList<>();

  @Builder.Default
  @Field("file_urls")
  List<String> legacyFileUrls = new ArrayList<>();

  @Builder.Default
  ESubmissionStatus status = ESubmissionStatus.PENDING;

  Integer grade;

  String feedback;

  @Field("submitted_at")
  Date submittedAt;
}
