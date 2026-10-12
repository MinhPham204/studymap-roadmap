package com.techmap.learning.service.impl;

import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.dto.request.assignment.UpdateAssignmentFileUrlRequest;
import com.techmap.learning.dto.request.assignment.UpdateAssignmentRequest;
import com.techmap.learning.dto.response.assignment.AssignmentResponse;
import com.techmap.learning.entity.Assignment;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.learning.mapper.AssignmentMapper;
import com.techmap.learning.repository.impl.AssignmentRepository;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AssignmentServiceImplTest {

  @Mock
  private AssignmentRepository assignmentRepository;

  @Mock
  private RoadMapRepository roadMapRepository;

  @Mock
  private AssignmentMapper assignmentMapper;

  @InjectMocks
  private AssignmentServiceImpl assignmentService;

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void createAssignment_setsTeacherAndRoadmapOnSavedAssignment() {
    authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");

    String roadmapId = "roadmap-1";
    RoadMap roadmap = RoadMap.builder()
        .ownerId("teacher-1")
        .permissions(List.of())
        .build();
    roadmap.setId(roadmapId);

    CreateAssignmentRequest request = new CreateAssignmentRequest(
        "Week 1 Reflection",
        "Describe what you learned",
        EAssignmentType.TEXT_SUBMISSION,
        true,
        null,
        null);

    Assignment mappedAssignment = new Assignment();
    AssignmentResponse response = AssignmentResponse.builder()
        .id("assignment-1")
        .roadmapId(roadmapId)
        .teacherId("teacher-1")
        .build();

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadmap));
    when(assignmentMapper.toAssignment(request)).thenReturn(mappedAssignment);
    when(assignmentRepository.save(any(Assignment.class))).thenAnswer(invocation -> invocation.getArgument(0));
    when(assignmentMapper.toAssignmentResponse(any(Assignment.class))).thenReturn(response);

    AssignmentResponse result = assignmentService.createAssignment(roadmapId, request);

    ArgumentCaptor<Assignment> captor = ArgumentCaptor.forClass(Assignment.class);
    verify(assignmentRepository).save(captor.capture());

    assertThat(captor.getValue().getRoadmapId()).isEqualTo(roadmapId);
    assertThat(captor.getValue().getTeacherId()).isEqualTo("teacher-1");
    assertThat(result.getRoadmapId()).isEqualTo(roadmapId);
    assertThat(result.getTeacherId()).isEqualTo("teacher-1");
  }

  @Test
  void createAssignment_throwsWhenTeacherCannotEditRoadmap() {
    authenticate("teacher-2", "Teacher Two", "ROLE_TEACHER");

    String roadmapId = "roadmap-1";
    RoadMap roadmap = RoadMap.builder()
        .ownerId("teacher-1")
        .permissions(List.of(
            RoadMapAccessPermission.builder()
                .userId("teacher-2")
                .permission(ERoadMapPermission.VIEW)
                .build()))
        .build();
    roadmap.setId(roadmapId);

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadmap));

    assertThatThrownBy(() -> assignmentService.createAssignment(
        roadmapId,
        new CreateAssignmentRequest("Task", null, EAssignmentType.TEXT_SUBMISSION, true, null, null)))
        .isInstanceOfSatisfying(AppException.class,
            exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.CANNOT_ACCESS_RESOURCE));
    verify(assignmentRepository, never()).save(any(Assignment.class));
  }

  @Test
  void updateAssignment_throwsWhenCurrentTeacherDoesNotOwnAssignment() {
    authenticate("teacher-2", "Teacher Two", "ROLE_TEACHER");

    Assignment assignment = Assignment.builder()
        .teacherId("teacher-1")
        .type(EAssignmentType.TEXT_SUBMISSION)
        .build();
    assignment.setId("assignment-1");

    when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));

    assertThatThrownBy(() -> assignmentService.updateAssignment(
        "assignment-1",
        new UpdateAssignmentRequest("Updated title", null, null, null, null)))
        .isInstanceOfSatisfying(AppException.class,
            exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    verify(assignmentRepository, never()).save(any(Assignment.class));
  }

  @Test
  void updateFileUrl_rejectsTextSubmissionAssignments() {
    authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");

    Assignment assignment = Assignment.builder()
        .teacherId("teacher-1")
        .type(EAssignmentType.TEXT_SUBMISSION)
        .build();
    assignment.setId("assignment-1");

    when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));

    assertThatThrownBy(() -> assignmentService.updateFileUrl(
        "assignment-1",
        new UpdateAssignmentFileUrlRequest("https://files.example.com/material.pdf")))
        .isInstanceOfSatisfying(AppException.class,
            exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.ASSIGNMENT_TYPE_MISMATCH));
    verify(assignmentRepository, never()).save(any(Assignment.class));
  }

  private void authenticate(String userId, String name, String role) {
    Jwt jwt = Jwt.withTokenValue("token")
        .header("alg", "none")
        .subject(userId)
        .claim("name", name)
        .build();

    JwtAuthenticationToken authentication = new JwtAuthenticationToken(
        jwt,
        List.of(new SimpleGrantedAuthority(role)));

    SecurityContextHolder.getContext().setAuthentication(authentication);
  }
}
