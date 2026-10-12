package com.techmap.learning.mapper;

import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.dto.response.assignment.AssignmentResponse;
import com.techmap.learning.entity.Assignment;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface AssignmentMapper {

  AssignmentResponse toAssignmentResponse(Assignment assignment);

  @Mapping(target = "roadmapId", ignore = true)
  @Mapping(target = "teacherId", ignore = true)
  @Mapping(target = "fileUrl", ignore = true)
  Assignment toAssignment(CreateAssignmentRequest request);
}

