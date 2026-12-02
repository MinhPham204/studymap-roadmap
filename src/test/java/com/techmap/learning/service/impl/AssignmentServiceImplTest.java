package com.techmap.learning.service.impl;

import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.dto.request.DuplicateContentRequest;
import com.techmap.learning.dto.request.assignment.UpdateAssignmentFileUrlRequest;
import com.techmap.learning.dto.request.assignment.UpdateAssignmentRequest;
import com.techmap.learning.dto.response.assignment.AssignmentResponse;
import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.learning.mapper.AssignmentMapper;
import com.techmap.learning.repository.impl.AssignmentRepository;
import com.techmap.learning.repository.impl.AssignmentSubmissionRepository;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassRoadmapAllocationDtos.AllocationActivity;
import com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import com.techmap.learning.service.AssetDuplicateRequestService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AssignmentServiceImplTest {

  @BeforeEach
  void allowMutableAssetsByDefault() {
    org.mockito.Mockito.lenient().when(assetMutationGuard.isMutable(any(), org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(true);
    org.mockito.Mockito.lenient().when(duplicateRequests.reserve(any(), any(), any(), any(), any()))
        .thenReturn(new AssetDuplicateRequestService.Reservation("reservation", null));
  }

  @Mock
  private AssignmentRepository assignmentRepository;

  @Mock
  private RoadMapRepository roadMapRepository;

  @Mock
  private AssignmentMapper assignmentMapper;

  @Mock
  private AssignmentSubmissionRepository assignmentSubmissionRepository;

  @Mock
  private ClassRoadmapAllocationService allocations;

  @Mock
  private com.techmap.roadmap.service.impl.RoadmapVersionService roadmapVersionService;

  @Mock
  private RoadmapAssetMutationGuard assetMutationGuard;

  @Mock
  private AssetDuplicateRequestService duplicateRequests;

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
  void createLibraryAssignmentListsAnUnattachedAssetWithoutLearnerVisibility() {
    authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");
    CreateAssignmentRequest request = new CreateAssignmentRequest("Library assignment", "Description",
        EAssignmentType.FILE_UPLOAD, false, null, null);
    Assignment mapped = new Assignment();
    when(assignmentMapper.toAssignment(request)).thenReturn(mapped);
    when(assignmentRepository.save(any(Assignment.class))).thenAnswer(invocation -> invocation.getArgument(0));
    when(assignmentMapper.toAssignmentResponse(any(Assignment.class))).thenReturn(AssignmentResponse.builder().id("assignment-1").build());

    assignmentService.createLibraryAssignment(request);

    ArgumentCaptor<Assignment> captor = ArgumentCaptor.forClass(Assignment.class);
    verify(assignmentRepository).save(captor.capture());
    assertThat(captor.getValue().getLibraryListed()).isTrue();
    assertThat(captor.getValue().getRoadmapId()).isNull();
    assertThat(captor.getValue().getAllocationId()).isNull();
    assertThat(captor.getValue().getRoadmapVersionId()).isNull();
    assertThat(captor.getValue().isVisible()).isFalse();
    verifyNoInteractions(roadMapRepository);
  }

  @Test
  void duplicateAssignmentCreatesUnassignedDraftWithoutDeadlineOrAllocation() {
    authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");
    Assignment source = Assignment.builder().teacherId("teacher-1").roadmapId("roadmap-1")
        .allocationId("allocation-1").roadmapVersionId("legacy-version").title("Old")
        .description("Prompt").type(EAssignmentType.FILE_UPLOAD).visible(true)
        .startDate(new java.util.Date()).endDate(new java.util.Date()).fileUrl("file-id").build();
    source.setId("assignment-source");
    when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-source")).thenReturn(Optional.of(source));
    when(assignmentRepository.save(any(Assignment.class))).thenAnswer(invocation -> invocation.getArgument(0));
    when(assignmentMapper.toAssignmentResponse(any(Assignment.class))).thenReturn(AssignmentResponse.builder().title("Copy").build());

    assignmentService.duplicateAssignment("assignment-source", new DuplicateContentRequest("Copy", "duplicate-request"));

    ArgumentCaptor<Assignment> captor = ArgumentCaptor.forClass(Assignment.class);
    verify(assignmentRepository).save(captor.capture());
    Assignment copy = captor.getValue();
    assertThat(copy.getId()).isNull();
    assertThat(copy.getRoadmapId()).isNull();
    assertThat(copy.getAllocationId()).isNull();
    assertThat(copy.getRoadmapVersionId()).isNull();
    assertThat(copy.getStartDate()).isNull();
    assertThat(copy.getEndDate()).isNull();
    assertThat(copy.isVisible()).isFalse();
    assertThat(copy.getFileUrl()).isEqualTo("file-id");
  }

  @Test
  void teacherWorkspaceDifferentiatesPublishedPlacementAndLegacyAssignments() {
    authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");
    var allocation = ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1")
        .roadmapId("roadmap-1").roadmapVersionId("legacy-version").build();
    var shared = Assignment.builder().title("Shared").visible(false).build(); shared.setId("shared");
    var assigned = Assignment.builder().title("Assigned").visible(true).build(); assigned.setId("assigned");
    var legacy = Assignment.builder().title("Legacy").build(); legacy.setId("legacy");
    when(allocations.requireTeacherAllocation("allocation-1", "teacher-1")).thenReturn(allocation);
    when(roadmapVersionService.getCurrent("roadmap-1")).thenReturn(
        com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder().name("Java").build());
    when(allocations.learningItems("class-1", "allocation-1", "teacher-1")).thenReturn(List.of(
        new AllocationActivity("shared-id", null, null, AssetType.ASSIGNMENT, "shared", "Shared", false, null, null),
        new AllocationActivity("assigned-id", "placement", null, AssetType.ASSIGNMENT, "assigned", "Assigned", false, null, null)));
    when(assignmentRepository.findByTeacherIdAndAllocationIdAndIsDeletedFalse(
        org.mockito.ArgumentMatchers.eq("teacher-1"), org.mockito.ArgumentMatchers.eq("allocation-1"), any()))
        .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(legacy)));
    when(assignmentRepository.findByIdAndIsDeletedFalse("shared")).thenReturn(Optional.of(shared));
    when(assignmentRepository.findByIdAndIsDeletedFalse("assigned")).thenReturn(Optional.of(assigned));
    when(assignmentMapper.toAssignmentResponse(any(Assignment.class))).thenAnswer(call -> {
      Assignment item = call.getArgument(0);
      return AssignmentResponse.builder().id(item.getId()).visible(item.isVisible()).build();
    });

    var results = assignmentService.getMyAssignments("roadmap-1", 1, 20, "allocation-1").getData();
    assertThat(results).extracting(AssignmentResponse::getAssignmentSource)
        .containsExactly("PUBLISHED_ROADMAP", "CLASS_PLACEMENT", "LEGACY");
    assertThat(results.getFirst().isVisible()).isFalse();
  }

  @Test
  void overviewKeepsTheSameAssignmentAndSubmissionSeparateAcrossClasses() {
    authenticate("student-1", "Student One", "ROLE_STUDENT");
    var first = new ClassRoadmapAllocation();
    first.setId("allocation-1");
    first.setClassId("class-1");
    first.setRoadmapId("roadmap-1");
    var second = new ClassRoadmapAllocation();
    second.setId("allocation-2");
    second.setClassId("class-2");
    second.setRoadmapId("roadmap-1");
    var roadmap = RoadMap.builder().name("Java").build();
    roadmap.setId("roadmap-1");
    var assignment = Assignment.builder().title("Reflection").build();
    assignment.setId("assignment-1");
    var submission = AssignmentSubmission.builder().allocationId("allocation-1")
        .logicalActivityId("activity").submittedAt(java.util.Date.from(Instant.EPOCH)).build();
    submission.setId("submission-1");
    when(allocations.listLearnerAllocations("student-1")).thenReturn(List.of(
        new ClassRoadmapAllocationService.LearnerAllocation(first, "Class A"),
        new ClassRoadmapAllocationService.LearnerAllocation(second, "Class B")));
    when(roadMapRepository.findAllById(List.of("roadmap-1"))).thenReturn(List.of(roadmap));
    when(allocations.learningItems("class-1", "allocation-1", "student-1")).thenReturn(List.of(
        new AllocationActivity("activity", null, "node-1", AssetType.ASSIGNMENT, "assignment-1", "Reflection", true, null, Instant.EPOCH)));
    when(allocations.learningItems("class-2", "allocation-2", "student-1")).thenReturn(List.of(
        new AllocationActivity("activity", null, "node-1", AssetType.ASSIGNMENT, "assignment-1", "Reflection", true, null, Instant.EPOCH.plusSeconds(60))));
    when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));
    when(assignmentMapper.toAssignmentResponse(assignment)).thenAnswer(call -> AssignmentResponse.builder().id("assignment-1").build());
    when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc(
        "assignment-1", "student-1")).thenReturn(List.of(submission));

    var result = assignmentService.getStudentWorkspace(null, 1, 20);

    assertThat(result.getTotalElements()).isEqualTo(2);
    assertThat(result.getData()).extracting(AssignmentResponse::getClassName).containsExactly("Class A", "Class B");
    assertThat(result.getData()).extracting(AssignmentResponse::getAllocationId).containsExactly("allocation-1", "allocation-2");
    assertThat(result.getData()).extracting(AssignmentResponse::getSubmissionId).containsExactly("submission-1", null);
    assertThat(result.getData()).extracting(AssignmentResponse::getWorkspaceStatus).containsExactly("SUBMITTED", "OVERDUE");
  }

  @Test
  void historicalWorkspaceReturnsOnlyTheSelectedVersionAndItsSavedUnsubmittedSubmission() {
    authenticate("student-1", "Student One", "ROLE_STUDENT");
    ClassRoadmapAllocation current = new ClassRoadmapAllocation();
    current.setId("allocation-1"); current.setRoadmapId("roadmap-1"); current.setRoadmapVersionId("version-2");
    RoadMap roadmap = RoadMap.builder().name("Java").build(); roadmap.setId("roadmap-1");
    Assignment assignment = Assignment.builder().roadmapId("roadmap-1").allocationId("allocation-1")
        .roadmapVersionId("version-1").title("Old assignment").visible(true).build();
    assignment.setId("assignment-1");
    AssignmentSubmission saved = AssignmentSubmission.builder().assignmentId("assignment-1")
        .studentId("student-1").allocationId("allocation-1").roadmapVersionId("version-1")
        .textContent("Saved draft text").fileIds(List.of("file-1")).submittedAt(null).build();
    saved.setId("submission-1");
    AssignmentResponse response = AssignmentResponse.builder().id("assignment-1").build();
    when(allocations.requireLearnerAllocation("allocation-1", "student-1")).thenReturn(current);
    when(allocations.requireHistoricalLearnerVersion("allocation-1", "roadmap-1", "version-1", "student-1"))
        .thenReturn(current);
    when(roadMapRepository.findByIdAndIsDeletedFalse("roadmap-1")).thenReturn(Optional.of(roadmap));
    when(assignmentRepository.findByAllocationIdAndRoadmapVersionIdAndVisibleTrueAndIsDeletedFalse(
        org.mockito.ArgumentMatchers.eq("allocation-1"), org.mockito.ArgumentMatchers.eq("version-1"), any()))
        .thenReturn(List.of(assignment));
    when(assignmentMapper.toAssignmentResponse(assignment)).thenReturn(response);
    when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdAndIsDeletedFalse("assignment-1", "student-1"))
        .thenReturn(Optional.of(saved));

    var result = assignmentService.getStudentWorkspace("roadmap-1", 1, 20, "allocation-1", "version-1");

    assertThat(result.getData()).hasSize(1);
    assertThat(result.getData().get(0).getSubmissionId()).isEqualTo("submission-1");
    assertThat(result.getData().get(0).getWorkspaceStatus()).isEqualTo("ACTIVE");
    verify(assignmentRepository).findByAllocationIdAndRoadmapVersionIdAndVisibleTrueAndIsDeletedFalse(
        org.mockito.ArgumentMatchers.eq("allocation-1"), org.mockito.ArgumentMatchers.eq("version-1"),
        org.mockito.ArgumentMatchers.any());
  }

  @Test
  void createAssignmentPinsServerResolvedAllocationAndPublishedVersion() {
    authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");
    String roadmapId = "roadmap-1";
    RoadMap roadmap = RoadMap.builder().ownerId("teacher-1").permissions(List.of()).build();
    roadmap.setId(roadmapId);
    ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
    allocation.setId("allocation-1");
    allocation.setRoadmapId(roadmapId);
    allocation.setRoadmapVersionId("version-2");
    CreateAssignmentRequest request = new CreateAssignmentRequest("Week 2", "", EAssignmentType.TEXT_SUBMISSION,
        true, null, null, "allocation-1");
    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadmap));
    when(allocations.requireTeacherAllocation("allocation-1", "teacher-1")).thenReturn(allocation);
    when(assignmentMapper.toAssignment(request)).thenReturn(new Assignment());
    when(assignmentRepository.save(any(Assignment.class))).thenAnswer(invocation -> invocation.getArgument(0));
    when(assignmentMapper.toAssignmentResponse(any(Assignment.class))).thenReturn(new AssignmentResponse());

    assignmentService.createAssignment(roadmapId, request);

    verify(assignmentRepository).save(argThat(assignment -> "allocation-1".equals(assignment.getAllocationId())
        && "version-2".equals(assignment.getRoadmapVersionId())));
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

  /** Assignment writes on an asset attached to Published or a class placement must be refused untouched. */
  @Test
  void immutableAssignmentRejectsUpdateFileUrlAndDelete() {
    authenticate("teacher-1", "Teacher", "ROLE_TEACHER");
    Assignment assignment = Assignment.builder().teacherId("teacher-1").roadmapId("roadmap-1")
        .title("In class").visible(true).fileUrl("file-1").build();
    assignment.setId("assignment-locked");
    when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-locked")).thenReturn(Optional.of(assignment));
    when(assetMutationGuard.isMutable(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.ASSIGNMENT,
        "assignment-locked")).thenReturn(false);
    java.util.Map<String, org.junit.jupiter.api.function.Executable> writes = new java.util.LinkedHashMap<>();
    writes.put("updateAssignment", () -> assignmentService.updateAssignment("assignment-locked",
        new com.techmap.learning.dto.request.assignment.UpdateAssignmentRequest("Changed", null, null, null, null)));
    writes.put("updateFileUrl", () -> assignmentService.updateFileUrl("assignment-locked",
        new com.techmap.learning.dto.request.assignment.UpdateAssignmentFileUrlRequest("file-2")));
    writes.put("deleteAssignment", () -> assignmentService.deleteAssignment("assignment-locked"));

    writes.forEach((name, write) -> assertThatThrownBy(write::execute)
        .as(name)
        .isInstanceOfSatisfying(com.techmap.shared.exception.AppException.class,
            e -> assertThat(e.getErrorCode())
                .isEqualTo(com.techmap.shared.exception.ErrorCode.LEARNING_ASSET_IMMUTABLE)));

    verify(assignmentRepository, never()).save(any(Assignment.class));
    assertThat(assignment.getTitle()).isEqualTo("In class");
    assertThat(assignment.getFileUrl()).isEqualTo("file-1");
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
