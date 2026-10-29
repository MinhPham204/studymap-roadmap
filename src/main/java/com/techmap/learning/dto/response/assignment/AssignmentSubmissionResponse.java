package com.techmap.learning.dto.response.assignment;

import com.techmap.learning.enums.ESubmissionStatus;
import com.techmap.roadmap.dto.response.interaction.UserProfileInfo;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AssignmentSubmissionResponse {
  com.techmap.learning.entity.LearningScope scope;
  Boolean late;
  java.time.Instant effectiveDeadline;
  String id;
  String assignmentId;
  String roadmapId;
  String allocationId;
  String roadmapVersionId;
  String logicalActivityId;
  String placementId;
  String studentId;
  String studentName;
  UserProfileInfo studentProfile;
  String textContent;

  @Builder.Default
  List<AssignmentSubmissionFileResponse> files = new ArrayList<>();

  ESubmissionStatus status;
  Integer grade;
  String feedback;
  Date submittedAt;
}
