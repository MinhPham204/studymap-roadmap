package com.techmap.learning.mapper;

import com.techmap.learning.dto.response.assignment.AssignmentSubmissionResponse;
import com.techmap.learning.entity.AssignmentSubmission;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface AssignmentSubmissionMapper {

    AssignmentSubmissionResponse toAssignmentSubmissionResponse(AssignmentSubmission submission);
}

