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
    @CompoundIndex(name = "idx_submission_assignment_student_allocation_activity_round_unique", def = "{'assignment_id': 1, 'student_id': 1, 'allocation_id': 1, 'logical_activity_id': 1, 'submission_round': 1}", unique = true),
    @CompoundIndex(name = "idx_submission_assignment_list", def = "{'assignment_id': 1, 'is_deleted': 1, 'submitted_at': -1}")
})
public class AssignmentSubmission extends BaseDocument {

  @Indexed
  @Field("assignment_id")
  String assignmentId;

  @Field("roadmap_id")
  String roadmapId;

  @Field("roadmap_migration_id")
  String roadmapMigrationId;

  @Field("allocation_id")
  String allocationId;
  @Field("effective_deadline_at") java.time.Instant effectiveDeadlineAt;
  Boolean late;

  @Field("roadmap_version_id")
  String roadmapVersionId;

  @Field("asset_id")
  String assetId;

  @Field("logical_activity_id")
  String logicalActivityId;

  @Field("placement_id")
  String placementId;

  @Builder.Default
  @Field("submission_round")
  Integer submissionRound = 1;

  @Field("redo_requirement_id")
  String redoRequirementId;

  @Field("assignment_title_snapshot")
  String assignmentTitleSnapshot;

  @Field("assignment_description_snapshot")
  String assignmentDescriptionSnapshot;

  @Field("assignment_type_snapshot")
  String assignmentTypeSnapshot;

  @Field("assignment_file_url_snapshot")
  String assignmentFileUrlSnapshot;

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
