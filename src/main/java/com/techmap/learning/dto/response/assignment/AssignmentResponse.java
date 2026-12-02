package com.techmap.learning.dto.response.assignment;

import com.techmap.learning.enums.EAssignmentType;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.Date;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AssignmentResponse {
    String id;
    String roadmapId;
    String allocationId;
    String classId;
    String className;
    String logicalActivityId;
    java.time.Instant effectiveStartAt;
    java.time.Instant effectiveDeadlineAt;
    String roadmapVersionId;
    String teacherId;
    String title;
    String description;
    EAssignmentType type;
    boolean visible;
    Date startDate;
    Date endDate;
    String fileUrl;
    Date createdDate;
    Date updatedDate;
    String roadmapName;
    String workspaceStatus;
    String assignmentSource;
    Boolean canSubmit;
    Boolean canEditSubmission;
    Boolean canGrade;
    String submissionId;
    String submissionStatus;
    Date submittedAt;
    String feedback;
    Integer grade;
    Boolean gradeVisible;
}
