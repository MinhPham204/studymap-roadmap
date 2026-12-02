package com.techmap.learning.service.impl;

import com.memap.grpc.profile.UserProfileData;
import com.techmap.learning.dto.request.assignment.GradeSubmissionRequest;
import com.techmap.learning.dto.request.assignment.SubmitAssignmentRequest;
import com.techmap.learning.dto.response.assignment.AssignmentSubmissionFileResponse;
import com.techmap.learning.dto.response.assignment.AssignmentSubmissionResponse;
import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.LearningRedoRequirement;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassActivityPlacement;
import com.techmap.learning.enums.ESubmissionStatus;
import com.techmap.learning.mapper.AssignmentSubmissionMapper;
import com.techmap.learning.service.LearningRedoRequirementService;
import com.techmap.learning.repository.impl.AssignmentRepository;
import com.techmap.learning.repository.impl.AssignmentSubmissionRepository;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.roadmap.grpc.client.IStorageGrpcClient;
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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AssignmentSubmissionServiceImplTest {

    @Mock
    private AssignmentRepository assignmentRepository;

    @Mock
    private AssignmentSubmissionRepository assignmentSubmissionRepository;

    @Mock
    private AssignmentSubmissionMapper assignmentSubmissionMapper;

    @Mock
    private RoadMapRepository roadMapRepository;

    @Mock
    private IStorageGrpcClient storageGrpcClient;

    @Mock
    private IProfileGrpcClient profileGrpcClient;

    @Mock
    private ClassRoadmapAllocationService allocations;

    @Mock
    private MongoTemplate mongoTemplate;

    @Mock
    private LearningRedoRequirementService redoRequirements;

    /** Real sanitizer and policy: the behaviour under test is the actual cleaning, not a stub. */
    @org.mockito.Spy
    private com.techmap.learning.service.SubmissionTextPolicy textPolicy =
            new com.techmap.learning.service.SubmissionTextPolicy(new com.techmap.learning.service.SubmissionHtmlSanitizer(), 1_000);

    @InjectMocks
    private AssignmentSubmissionServiceImpl assignmentSubmissionService;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void removedPlacementAllowsOnlyAnExistingUnsubmittedRound() {
        when(allocations.requireLearnerActivity("allocation", "logical", RoadmapActivityAttachment.AssetType.ASSIGNMENT, "assignment", "student"))
                .thenThrow(new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));
        var allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").build();
        when(allocations.requireLearnerAllocation("allocation", "student")).thenReturn(allocation);
        when(mongoTemplate.findOne(any(org.springframework.data.mongodb.core.query.Query.class), org.mockito.ArgumentMatchers.eq(ClassActivityPlacement.class)))
                .thenReturn(ClassActivityPlacement.builder().id("placement").active(false).build());
        var draft = AssignmentSubmission.builder().allocationId("allocation").logicalActivityId("logical")
                .placementId("placement").status(ESubmissionStatus.PENDING).build();
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment", "student"))
                .thenReturn(List.of(draft));
        assertThat(assignmentSubmissionService.assignmentAccess("allocation", "logical", "assignment", "student").placementId()).isEqualTo("placement");
        draft.setSubmittedAt(new java.util.Date());
        assertThatThrownBy(() -> assignmentSubmissionService.assignmentAccess("allocation", "logical", "assignment", "student"))
                .isInstanceOf(AppException.class);
    }

    @Test
    void submit_createsPendingSubmissionForVisibleAssignment() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");

        Assignment assignment = Assignment.builder()
                .roadmapId("roadmap-1")
                .title("Reflection")
                .description("Explain one idea")
                .type(EAssignmentType.TEXT_SUBMISSION)
                .fileUrl("https://storage.example/assignment.pdf")
                .visible(true)
                .build();
        assignment.setId("assignment-1");

        RoadMap roadmap = accessibleRoadmap("teacher-1", "student-1");
        roadmap.setId("roadmap-1");

        SubmitAssignmentRequest request = SubmitAssignmentRequest.builder()
                .textContent("My reflection")
                .fileIds(List.of())
                .build();

        AssignmentSubmissionResponse response = AssignmentSubmissionResponse.builder()
                .id("submission-1")
                .assignmentId("assignment-1")
                .studentId("student-1")
                .studentName("Student One")
                .status(ESubmissionStatus.PENDING)
                .build();

        when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));
        when(roadMapRepository.findByIdAndIsDeletedFalse("roadmap-1")).thenReturn(Optional.of(roadmap));
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-1", "student-1"))
                .thenReturn(List.of());
        when(mongoTemplate.findById("roadmap-1", RoadmapPublishedCurrent.class)).thenReturn(
                RoadmapPublishedCurrent.builder().roadmapId("roadmap-1").attachments(List.of(
                        RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                                .assetType(RoadmapActivityAttachment.AssetType.ASSIGNMENT)
                                .assetId("assignment-1").scope(RoadmapActivityAttachment.Scope.ROADMAP).build()))
                        .build());
        when(assignmentSubmissionRepository.save(any(AssignmentSubmission.class))).thenAnswer(invocation -> {
            AssignmentSubmission saved = invocation.getArgument(0);
            saved.setId("submission-1");
            return saved;
        });
        when(assignmentSubmissionMapper.toAssignmentSubmissionResponse(any(AssignmentSubmission.class)))
                .thenReturn(response);
        when(profileGrpcClient.getUserProfiles(List.of("student-1"))).thenReturn(java.util.Map.of(
                "student-1",
                UserProfileData.newBuilder()
                        .setDisplayName("Student One")
                        .setAvatarUrl("https://cdn.example/avatar-student-1.png")
                        .build()));

        AssignmentSubmissionResponse result = assignmentSubmissionService.submit("assignment-1", request);

        ArgumentCaptor<AssignmentSubmission> captor = ArgumentCaptor.forClass(AssignmentSubmission.class);
        verify(assignmentSubmissionRepository).save(captor.capture());

        AssignmentSubmission saved = captor.getValue();
        assertThat(saved.getAssignmentId()).isEqualTo("assignment-1");
        assertThat(saved.getAssetId()).isEqualTo("assignment-1");
        assertThat(saved.getLogicalActivityId()).isEqualTo("activity-1");
        assertThat(saved.getAssignmentTitleSnapshot()).isEqualTo("Reflection");
        assertThat(saved.getAssignmentDescriptionSnapshot()).isEqualTo("Explain one idea");
        assertThat(saved.getAssignmentTypeSnapshot()).isEqualTo(EAssignmentType.TEXT_SUBMISSION.name());
        assertThat(saved.getAssignmentFileUrlSnapshot()).isEqualTo("https://storage.example/assignment.pdf");
        assertThat(saved.getRoadmapId()).isEqualTo("roadmap-1");
        assertThat(saved.getStudentId()).isEqualTo("student-1");
        assertThat(saved.getStudentName()).isEqualTo("Student One");
        assertThat(saved.getTextContent()).isEqualTo("My reflection");
        assertThat(saved.getFileIds()).isEmpty();
        assertThat(saved.getStatus()).isEqualTo(ESubmissionStatus.PENDING);
        assertThat(saved.getSubmittedAt()).isNotNull();
        assertThat(result.getStudentProfile()).isNotNull();
        assertThat(result.getStudentProfile().getAvatarUrl()).isEqualTo("https://cdn.example/avatar-student-1.png");
        assertThat(result.getStatus()).isEqualTo(ESubmissionStatus.PENDING);
    }

    @Test
    void submit_acceptsOwnedXlsxFileForFileUploadAssignment() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        Assignment assignment = Assignment.builder().roadmapId("roadmap-1").type(EAssignmentType.FILE_UPLOAD).visible(true).build();
        assignment.setId("assignment-1");
        RoadMap roadmap = accessibleRoadmap("teacher-1", "student-1"); roadmap.setId("roadmap-1");
        AssignmentSubmissionFileResponse file = AssignmentSubmissionFileResponse.builder().fileId("file-1")
                .originalName("project.xlsx").contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .size(1024L).ownerId("student-1").build();
        when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));
        when(roadMapRepository.findByIdAndIsDeletedFalse("roadmap-1")).thenReturn(Optional.of(roadmap));
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-1", "student-1"))
                .thenReturn(List.of());
        when(storageGrpcClient.getFilesByIds(List.of("file-1"))).thenReturn(List.of(file), List.of(file));
        when(assignmentSubmissionRepository.save(any(AssignmentSubmission.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(assignmentSubmissionMapper.toAssignmentSubmissionResponse(any())).thenReturn(AssignmentSubmissionResponse.builder().build());
        when(profileGrpcClient.getUserProfiles(List.of("student-1"))).thenReturn(java.util.Map.of());

        assignmentSubmissionService.submit("assignment-1", SubmitAssignmentRequest.builder().fileIds(List.of("file-1")).build());

        verify(assignmentSubmissionRepository).save(org.mockito.ArgumentMatchers.argThat(saved -> saved.getFileIds().equals(List.of("file-1"))));
    }

    @Test
    void submit_rejectsSpoofedMimeAndOversizedOrForeignFiles() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        Assignment assignment = Assignment.builder().roadmapId("roadmap-1").type(EAssignmentType.FILE_UPLOAD).visible(true).build();
        assignment.setId("assignment-1");
        RoadMap roadmap = accessibleRoadmap("teacher-1", "student-1"); roadmap.setId("roadmap-1");
        when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));
        when(roadMapRepository.findByIdAndIsDeletedFalse("roadmap-1")).thenReturn(Optional.of(roadmap));
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-1", "student-1"))
                .thenReturn(List.of());

        for (AssignmentSubmissionFileResponse file : List.of(
                AssignmentSubmissionFileResponse.builder().fileId("file-1").originalName("report.pdf").contentType("image/png").size(100L).ownerId("student-1").build(),
                AssignmentSubmissionFileResponse.builder().fileId("file-1").originalName("work.py").contentType("text/plain").size(10L * 1024 * 1024 + 1).ownerId("student-1").build(),
                AssignmentSubmissionFileResponse.builder().fileId("file-1").originalName("work.py").contentType("text/plain").size(100L).ownerId("another-student").build())) {
            when(storageGrpcClient.getFilesByIds(List.of("file-1"))).thenReturn(List.of(file));
            assertThatThrownBy(() -> assignmentSubmissionService.submit("assignment-1",
                    SubmitAssignmentRequest.builder().fileIds(List.of("file-1")).build()))
                    .isInstanceOf(AppException.class);
        }
        verify(assignmentSubmissionRepository, never()).save(any(AssignmentSubmission.class));
    }

    @Test
    void submitWithRedoRequirementCreatesNewRoundWithoutChangingOldSubmission() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        Assignment assignment = Assignment.builder().roadmapId("roadmap-1").allocationId("allocation-1")
                .title("Updated work").description("New instructions").type(EAssignmentType.TEXT_SUBMISSION)
                .visible(true).build();
        assignment.setId("assignment-1");
        ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
        allocation.setId("allocation-1"); allocation.setRoadmapId("roadmap-1"); allocation.setRoadmapVersionId("current-v2");
        AssignmentSubmission old = AssignmentSubmission.builder().assignmentId("assignment-1").studentId("student-1")
                .allocationId("allocation-1").logicalActivityId("activity-1")
                .submissionRound(1).textContent("Original answer").submittedAt(new java.util.Date())
                .status(ESubmissionStatus.GRADED).grade(85).feedback("Well done").fileIds(new java.util.ArrayList<>(List.of("file-old"))).build();
        old.setId("submission-old");
        LearningRedoRequirement requirement = LearningRedoRequirement.builder().id("redo-1").build();
        when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));
        when(allocations.requireLearnerActivity("allocation-1", null, RoadmapActivityAttachment.AssetType.ASSIGNMENT, "assignment-1", "student-1"))
                .thenReturn(new ClassRoadmapAllocationService.ActivityAccess(allocation, "activity-1", "placement-1", null));
        when(allocations.effectiveSchedule(allocation, null, "activity-1"))
                .thenReturn(new com.techmap.classes.ClassRoadmapAllocationDtos.EffectiveSchedule(null, null));
        when(redoRequirements.pending("allocation-1", "activity-1", "assignment-1", "student-1")).thenReturn(requirement);
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-1", "student-1"))
                .thenReturn(List.of(old));
        when(assignmentSubmissionRepository.save(any(AssignmentSubmission.class))).thenAnswer(invocation -> {
            AssignmentSubmission saved = invocation.getArgument(0); saved.setId("submission-redo"); return saved;
        });
        when(assignmentSubmissionMapper.toAssignmentSubmissionResponse(any(AssignmentSubmission.class)))
                .thenReturn(AssignmentSubmissionResponse.builder().build());
        when(profileGrpcClient.getUserProfiles(List.of("student-1"))).thenReturn(java.util.Map.of());

        assignmentSubmissionService.submit("assignment-1",
                SubmitAssignmentRequest.builder().textContent("Revised answer").build());

        ArgumentCaptor<AssignmentSubmission> captor = ArgumentCaptor.forClass(AssignmentSubmission.class);
        verify(assignmentSubmissionRepository).save(captor.capture());
        assertThat(captor.getValue().getSubmissionRound()).isEqualTo(2);
        assertThat(captor.getValue().getRedoRequirementId()).isEqualTo("redo-1");
        assertThat(captor.getValue().getTextContent()).isEqualTo("Revised answer");
        assertThat(old.getSubmissionRound()).isEqualTo(1);
        assertThat(old.getTextContent()).isEqualTo("Original answer");
        // the earlier round keeps its grade, feedback, status and file references
        assertThat(old.getGrade()).isEqualTo(85);
        assertThat(old.getFeedback()).isEqualTo("Well done");
        assertThat(old.getStatus()).isEqualTo(ESubmissionStatus.GRADED);
        assertThat(old.getFileIds()).containsExactly("file-old");
        // the new round starts pending: no grade, no feedback, and does not inherit the old file
        assertThat(captor.getValue().getStatus()).isEqualTo(ESubmissionStatus.PENDING);
        assertThat(captor.getValue().getGrade()).isNull();
        assertThat(captor.getValue().getFeedback()).isNull();
        assertThat(captor.getValue().getFileIds()).doesNotContain("file-old");
        verify(redoRequirements).complete("redo-1", "submission-redo");
    }

    @Test
    void getMySubmission_enrichesResolvedFilesAndFallsBackGracefully() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");

        Assignment assignment = Assignment.builder()
                .roadmapId("roadmap-1")
                .type(EAssignmentType.FILE_UPLOAD)
                .visible(true)
                .build();
        assignment.setId("assignment-1");

        RoadMap roadmap = accessibleRoadmap("teacher-1", "student-1");
        roadmap.setId("roadmap-1");

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .assignmentId("assignment-1")
                .roadmapId("roadmap-1")
                .studentId("student-1")
                .studentName("Student One")
                .fileIds(List.of("file-1", "missing-file"))
                .status(ESubmissionStatus.PENDING)
                .build();

        AssignmentSubmissionResponse mappedResponse = AssignmentSubmissionResponse.builder()
                .id("submission-1")
                .assignmentId("assignment-1")
                .roadmapId("roadmap-1")
                .studentId("student-1")
                .studentName("Student One")
                .status(ESubmissionStatus.PENDING)
                .build();

        when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));
        when(roadMapRepository.findByIdAndIsDeletedFalse("roadmap-1")).thenReturn(Optional.of(roadmap));
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-1", "student-1"))
                .thenReturn(List.of(submission));
        when(assignmentSubmissionMapper.toAssignmentSubmissionResponse(submission)).thenReturn(mappedResponse);
        when(storageGrpcClient.getFilesByIds(List.of("file-1", "missing-file"))).thenReturn(List.of(
                AssignmentSubmissionFileResponse.builder()
                        .fileId("file-1")
                        .name("stored-file-1.pdf")
                        .originalName("report.pdf")
                        .contentType("application/pdf")
                        .size(2048L)
                        .downloadUrl("http://storage/file/file-1/download")
                        .build()));
        when(profileGrpcClient.getUserProfiles(List.of("student-1"))).thenReturn(java.util.Map.of(
                "student-1",
                UserProfileData.newBuilder()
                        .setDisplayName("Student One")
                        .setAvatarUrl("https://cdn.example/avatar-student-1.png")
                        .build()));

        AssignmentSubmissionResponse result = assignmentSubmissionService.getMySubmission("assignment-1");

        assertThat(result.getFiles()).hasSize(1);
        assertThat(result.getFiles().getFirst().getFileId()).isEqualTo("file-1");
        assertThat(result.getStudentProfile()).isNotNull();
        assertThat(result.getStudentProfile().getAvatarUrl()).isEqualTo("https://cdn.example/avatar-student-1.png");
    }

    @Test
    void getMySubmission_returnsSubmissionWhenStorageLookupFails() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");

        Assignment assignment = Assignment.builder()
                .roadmapId("roadmap-1")
                .type(EAssignmentType.FILE_UPLOAD)
                .visible(true)
                .build();
        assignment.setId("assignment-1");

        RoadMap roadmap = accessibleRoadmap("teacher-1", "student-1");
        roadmap.setId("roadmap-1");

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .assignmentId("assignment-1")
                .roadmapId("roadmap-1")
                .studentId("student-1")
                .fileIds(List.of("file-1"))
                .status(ESubmissionStatus.PENDING)
                .build();

        AssignmentSubmissionResponse mappedResponse = AssignmentSubmissionResponse.builder()
                .assignmentId("assignment-1")
                .roadmapId("roadmap-1")
                .studentId("student-1")
                .studentName("Student One")
                .status(ESubmissionStatus.PENDING)
                .build();

        when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));
        when(roadMapRepository.findByIdAndIsDeletedFalse("roadmap-1")).thenReturn(Optional.of(roadmap));
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-1", "student-1"))
                .thenReturn(List.of(submission));
        when(assignmentSubmissionMapper.toAssignmentSubmissionResponse(submission)).thenReturn(mappedResponse);
        when(storageGrpcClient.getFilesByIds(List.of("file-1"))).thenReturn(List.of());
        when(profileGrpcClient.getUserProfiles(List.of("student-1"))).thenReturn(java.util.Collections.emptyMap());

        AssignmentSubmissionResponse result = assignmentSubmissionService.getMySubmission("assignment-1");

        assertThat(result.getFiles()).isEmpty();
        assertThat(result.getStudentProfile()).isNotNull();
        assertThat(result.getStudentProfile().getDisplayName()).isEqualTo("Student One");
        assertThat(result.getStudentProfile().getAvatarUrl()).isEmpty();
    }

    @Test
    void submit_rejectsHiddenAssignmentsForStudents() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");

        Assignment assignment = Assignment.builder()
                .roadmapId("roadmap-1")
                .type(EAssignmentType.TEXT_SUBMISSION)
                .visible(false)
                .build();
        assignment.setId("assignment-1");

        RoadMap roadmap = accessibleRoadmap("teacher-1", "student-1");
        roadmap.setId("roadmap-1");

        when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));
        when(roadMapRepository.findByIdAndIsDeletedFalse("roadmap-1")).thenReturn(Optional.of(roadmap));

        assertThatThrownBy(() -> assignmentSubmissionService.submit(
                "assignment-1",
                SubmitAssignmentRequest.builder().textContent("Hidden work").build()))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.ASSIGNMENT_NOT_FOUND));
        verify(assignmentSubmissionRepository, never()).save(any(AssignmentSubmission.class));
    }

    @Test
    void submit_createsANewRoundAfterAPendingSubmissionWithoutMutatingThePreviousRound() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        Assignment assignment = textAssignment();
        stubFreshSubmitFlow(assignment);
        AssignmentSubmission previous = AssignmentSubmission.builder()
                .assignmentId("assignment-1").roadmapId("roadmap-1").studentId("student-1")
                .submissionRound(1).textContent("First answer").submittedAt(new java.util.Date())
                .status(ESubmissionStatus.PENDING).build();
        previous.setId("submission-old");
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-1", "student-1"))
                .thenReturn(List.of(previous));

        assignmentSubmissionService.submit(
                "assignment-1",
                SubmitAssignmentRequest.builder().textContent("Second try").build());

        ArgumentCaptor<AssignmentSubmission> captor = ArgumentCaptor.forClass(AssignmentSubmission.class);
        verify(assignmentSubmissionRepository).save(captor.capture());
        AssignmentSubmission next = captor.getValue();
        assertThat(next.getSubmissionRound()).isEqualTo(2);
        assertThat(next.getTextContent()).isEqualTo("Second try");
        assertThat(next.getStatus()).isEqualTo(ESubmissionStatus.PENDING);
        assertThat(previous.getSubmissionRound()).isEqualTo(1);
        assertThat(previous.getTextContent()).isEqualTo("First answer");
        assertThat(previous.getStatus()).isEqualTo(ESubmissionStatus.PENDING);
    }

    @Test
    void canSubmitExistingUnfinishedWorkFromHistoricalVersionAfterSwitch() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        Assignment assignment = Assignment.builder().roadmapId("roadmap-1").allocationId("allocation-1")
                .roadmapVersionId("version-1").type(EAssignmentType.TEXT_SUBMISSION).visible(true).build();
        assignment.setId("assignment-v1");
        ClassRoadmapAllocation current = new ClassRoadmapAllocation();
        current.setId("allocation-1"); current.setRoadmapId("roadmap-1"); current.setRoadmapVersionId("version-2");
        AssignmentSubmission existing = AssignmentSubmission.builder().assignmentId("assignment-v1")
                .studentId("student-1").studentName("Student One").allocationId("allocation-1")
                .roadmapVersionId("version-1").textContent("saved before switch").fileIds(List.of()).build();
        existing.setId("submission-v1");
        when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-v1")).thenReturn(Optional.of(assignment));
        when(allocations.requireLearnerAllocationForRoadmap("allocation-1", "roadmap-1", "student-1")).thenReturn(current);
        when(allocations.requireHistoricalLearnerVersion("allocation-1", "roadmap-1", "version-1", "student-1"))
                .thenReturn(current);
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-v1", "student-1"))
                .thenReturn(List.of(existing));
        when(assignmentSubmissionRepository.save(any(AssignmentSubmission.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(assignmentSubmissionMapper.toAssignmentSubmissionResponse(any(AssignmentSubmission.class)))
                .thenReturn(AssignmentSubmissionResponse.builder().assignmentId("assignment-v1").studentName("Student One").build());
        when(profileGrpcClient.getUserProfiles(List.of("student-1"))).thenReturn(java.util.Map.of());

        assignmentSubmissionService.submit("assignment-v1",
                SubmitAssignmentRequest.builder().textContent("completed V1 response").build());

        verify(assignmentSubmissionRepository).save(org.mockito.ArgumentMatchers.argThat(submission ->
                "submission-v1".equals(submission.getId())
                        && "version-1".equals(submission.getRoadmapVersionId())
                        && "completed V1 response".equals(submission.getTextContent())));
        verify(allocations).requireHistoricalLearnerVersion("allocation-1", "roadmap-1", "version-1", "student-1");
    }

    @Test
    void historicalSubmitCannotCreateNewWorkOrResubmitCompletedWork() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        Assignment assignment = Assignment.builder().roadmapId("roadmap-1").allocationId("allocation-1")
                .roadmapVersionId("version-1").type(EAssignmentType.TEXT_SUBMISSION).visible(true).build();
        assignment.setId("assignment-v1");
        ClassRoadmapAllocation current = new ClassRoadmapAllocation();
        current.setId("allocation-1"); current.setRoadmapId("roadmap-1"); current.setRoadmapVersionId("version-2");
        when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-v1")).thenReturn(Optional.of(assignment));
        when(allocations.requireLearnerAllocationForRoadmap("allocation-1", "roadmap-1", "student-1")).thenReturn(current);
        when(allocations.requireHistoricalLearnerVersion("allocation-1", "roadmap-1", "version-1", "student-1"))
                .thenReturn(current);
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-v1", "student-1"))
                .thenReturn(List.of());

        assertThatThrownBy(() -> assignmentSubmissionService.submit("assignment-v1",
                SubmitAssignmentRequest.builder().textContent("new work in old version").build()))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.CANNOT_ACCESS_RESOURCE));
        verify(assignmentSubmissionRepository, never()).save(any(AssignmentSubmission.class));

        AssignmentSubmission submitted = AssignmentSubmission.builder().assignmentId("assignment-v1")
                .studentId("student-1").allocationId("allocation-1").roadmapVersionId("version-1")
                .submittedAt(new java.util.Date()).build();
        submitted.setId("submission-v1");
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-v1", "student-1"))
                .thenReturn(List.of(submitted));
        assertThatThrownBy(() -> assignmentSubmissionService.submit("assignment-v1",
                SubmitAssignmentRequest.builder().textContent("replace submitted work").build()))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.CANNOT_ACCESS_RESOURCE));
        verify(assignmentSubmissionRepository, never()).save(any(AssignmentSubmission.class));
    }

    @Test
    void getSubmissions_usesBatchStorageLookupForAttachmentMetadata() {
        authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");

        Assignment assignment = Assignment.builder()
                .roadmapId("roadmap-1")
                .teacherId("teacher-1")
                .type(EAssignmentType.FILE_UPLOAD)
                .visible(true)
                .build();
        assignment.setId("assignment-1");

        AssignmentSubmission submissionOne = AssignmentSubmission.builder()
                .assignmentId("assignment-1")
                .studentId("student-1")
                .fileIds(List.of("file-1", "file-2"))
                .status(ESubmissionStatus.PENDING)
                .build();
        AssignmentSubmission submissionTwo = AssignmentSubmission.builder()
                .assignmentId("assignment-1")
                .studentId("student-2")
                .fileIds(List.of("file-2"))
                .status(ESubmissionStatus.PENDING)
                .build();

        when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));
        when(assignmentSubmissionRepository
                .findByAssignmentIdAndIsDeletedFalse(org.mockito.ArgumentMatchers.eq("assignment-1"), any()))
                .thenReturn(new PageImpl<>(List.of(submissionOne, submissionTwo)));
        when(assignmentSubmissionMapper.toAssignmentSubmissionResponse(submissionOne)).thenReturn(
                AssignmentSubmissionResponse.builder().assignmentId("assignment-1").studentId("student-1")
                        .studentName("Student One").build());
        when(assignmentSubmissionMapper.toAssignmentSubmissionResponse(submissionTwo)).thenReturn(
                AssignmentSubmissionResponse.builder().assignmentId("assignment-1").studentId("student-2")
                        .studentName("Student Two").build());
        when(storageGrpcClient.getFilesByIds(List.of("file-1", "file-2"))).thenReturn(List.of(
                AssignmentSubmissionFileResponse.builder().fileId("file-1").name("one.pdf").build(),
                AssignmentSubmissionFileResponse.builder().fileId("file-2").name("two.pdf").build()));
        when(profileGrpcClient.getUserProfiles(List.of("student-1", "student-2"))).thenReturn(java.util.Map.of(
                "student-1",
                UserProfileData.newBuilder().setDisplayName("Student One").setAvatarUrl("avatar-1").build(),
                "student-2",
                UserProfileData.newBuilder().setDisplayName("Student Two").setAvatarUrl("avatar-2").build()));

        var result = assignmentSubmissionService.getSubmissions("assignment-1", 1, 10);

        verify(storageGrpcClient).getFilesByIds(List.of("file-1", "file-2"));
        verify(profileGrpcClient).getUserProfiles(List.of("student-1", "student-2"));
        assertThat(result.getData()).hasSize(2);
        assertThat(result.getData().get(0).getFiles()).hasSize(2);
        assertThat(result.getData().get(1).getFiles()).hasSize(1);
        assertThat(result.getData().get(0).getStudentProfile().getAvatarUrl()).isEqualTo("avatar-1");
    }

    @Test
    void gradeSubmission_marksSubmissionAsGraded() {
        authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");

        Assignment assignment = Assignment.builder()
                .roadmapId("roadmap-1")
                .teacherId("teacher-1")
                .type(EAssignmentType.TEXT_SUBMISSION)
                .visible(true)
                .endDate(new java.util.Date(System.currentTimeMillis() - 60_000))
                .build();
        assignment.setId("assignment-1");

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .assignmentId("assignment-1")
                .studentId("student-1")
                .status(ESubmissionStatus.PENDING)
                .build();
        submission.setId("submission-1");

        AssignmentSubmissionResponse response = AssignmentSubmissionResponse.builder()
                .id("submission-1")
                .assignmentId("assignment-1")
                .grade(95)
                .feedback("Great job")
                .status(ESubmissionStatus.GRADED)
                .build();

        when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));
        when(assignmentSubmissionRepository.findById("submission-1")).thenReturn(Optional.of(submission));
        when(assignmentSubmissionRepository.save(any(AssignmentSubmission.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(assignmentSubmissionMapper.toAssignmentSubmissionResponse(any(AssignmentSubmission.class)))
                .thenReturn(response);

        AssignmentSubmissionResponse result = assignmentSubmissionService.gradeSubmission(
                "assignment-1",
                "submission-1",
                new GradeSubmissionRequest(95, "Great job"));

        ArgumentCaptor<AssignmentSubmission> captor = ArgumentCaptor.forClass(AssignmentSubmission.class);
        verify(assignmentSubmissionRepository).save(captor.capture());
        assertThat(captor.getValue().getGrade()).isEqualTo(95);
        assertThat(captor.getValue().getFeedback()).isEqualTo("Great job");
        assertThat(captor.getValue().getStatus()).isEqualTo(ESubmissionStatus.GRADED);
        assertThat(result.getStatus()).isEqualTo(ESubmissionStatus.GRADED);

        var notification = ArgumentCaptor.forClass(com.techmap.learning.service.AssignmentReviewNotificationOutbox.Entry.class);
        verify(mongoTemplate).insert(notification.capture());
        assertThat(notification.getValue().studentId()).isEqualTo("student-1");
        assertThat(notification.getValue().reference().assignmentId()).isEqualTo("assignment-1");

        assignmentSubmissionService.gradeSubmission("assignment-1", "submission-1", new GradeSubmissionRequest(95, "Great job"));
        verifyNoMoreInteractions(mongoTemplate);
    }

    private RoadMap accessibleRoadmap(String ownerId, String userId) {
        return RoadMap.builder()
                .ownerId(ownerId)
                .permissions(List.of(
                        RoadMapAccessPermission.builder()
                                .userId(userId)
                                .permission(ERoadMapPermission.VIEW)
                                .build()))
                .build();
    }

    // ---- Text submission safety: sanitizing on write and on read, size limit, empty-after-clean, error priority ----

    private Assignment textAssignment() {
        Assignment assignment = Assignment.builder().roadmapId("roadmap-1").type(EAssignmentType.TEXT_SUBMISSION).visible(true).build();
        assignment.setId("assignment-1");
        return assignment;
    }

    /** Stubs a first-time, allowed submission by student-1; lenient because some tests stop before using every stub. */
    private void stubFreshSubmitFlow(Assignment assignment) {
        RoadMap roadmap = accessibleRoadmap("teacher-1", "student-1");
        roadmap.setId("roadmap-1");
        lenient().when(assignmentRepository.findByIdAndIsDeletedFalse("assignment-1")).thenReturn(Optional.of(assignment));
        lenient().when(roadMapRepository.findByIdAndIsDeletedFalse("roadmap-1")).thenReturn(Optional.of(roadmap));
        lenient().when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-1", "student-1"))
                .thenReturn(List.of());
        lenient().when(mongoTemplate.findById("roadmap-1", RoadmapPublishedCurrent.class)).thenReturn(null);
        lenient().when(assignmentSubmissionRepository.save(any(AssignmentSubmission.class))).thenAnswer(invocation -> {
            AssignmentSubmission saved = invocation.getArgument(0); saved.setId("submission-1"); return saved;
        });
        // Mimic MapStruct: the response carries the entity's stored text.
        lenient().when(assignmentSubmissionMapper.toAssignmentSubmissionResponse(any(AssignmentSubmission.class))).thenAnswer(invocation -> {
            AssignmentSubmission entity = invocation.getArgument(0);
            return AssignmentSubmissionResponse.builder().studentId(entity.getStudentId()).textContent(entity.getTextContent()).build();
        });
        lenient().when(profileGrpcClient.getUserProfiles(any())).thenReturn(java.util.Map.of());
    }

    private AssignmentSubmission savedSubmission() {
        ArgumentCaptor<AssignmentSubmission> captor = ArgumentCaptor.forClass(AssignmentSubmission.class);
        verify(assignmentSubmissionRepository).save(captor.capture());
        return captor.getValue();
    }

    private void assertValidationRejected(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.METHOD_ARGUMENT_NOT_VALID));
        verify(assignmentSubmissionRepository, never()).save(any(AssignmentSubmission.class));
    }

    @Test
    void submit_storesSanitizedTextAndKeepsEditorFormatting() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        stubFreshSubmitFlow(textAssignment());
        String raw = "<p style=\"text-align:center\">Bài làm</p><script>steal()</script><img src=x onerror=steal()><a href=\"javascript:alert(1)\">x</a>";

        AssignmentSubmissionResponse result = assignmentSubmissionService.submit("assignment-1",
                SubmitAssignmentRequest.builder().textContent(raw).build());

        assertThat(savedSubmission().getTextContent()).isEqualTo("<p style=\"text-align:center\">Bài làm</p>x");
        assertThat(result.getTextContent()).isEqualTo("<p style=\"text-align:center\">Bài làm</p>x");
    }

    @Test
    void submit_acceptsTextExactlyAtTheLimit() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        stubFreshSubmitFlow(textAssignment());

        assignmentSubmissionService.submit("assignment-1", SubmitAssignmentRequest.builder().textContent("a".repeat(1_000)).build());

        assertThat(savedSubmission().getTextContent()).hasSize(1_000);
    }

    @Test
    void submit_rejectsTextOverTheLimitBeforeAnyLookupOrWrite() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");

        assertValidationRejected(() -> assignmentSubmissionService.submit("assignment-1",
                SubmitAssignmentRequest.builder().textContent("a".repeat(1_001)).build()));

        verifyNoInteractions(assignmentRepository, roadMapRepository, allocations, redoRequirements, mongoTemplate);
        verifyNoInteractions(assignmentSubmissionRepository);
    }

    @Test
    void submit_rejectsTextThatIsOnlyActiveContentWithoutFiles() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        stubFreshSubmitFlow(textAssignment());
        String onlyActive = "<script>steal()</script><img src=x onerror=steal()>";

        assertValidationRejected(() -> assignmentSubmissionService.submit("assignment-1",
                SubmitAssignmentRequest.builder().textContent(onlyActive).build()));
        assertValidationRejected(() -> assignmentSubmissionService.submit("assignment-1",
                SubmitAssignmentRequest.builder().textContent(onlyActive).fileIds(List.of(" ", "")).build())); // blank ids are not files
    }

    @Test
    void submit_keepsFilesAndDropsTextThatIsOnlyActiveContentForFileUploadAssignment() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        Assignment assignment = Assignment.builder().roadmapId("roadmap-1").type(EAssignmentType.FILE_UPLOAD).visible(true).build();
        assignment.setId("assignment-1");
        stubFreshSubmitFlow(assignment);
        AssignmentSubmissionFileResponse file = AssignmentSubmissionFileResponse.builder().fileId("file-1")
                .originalName("project.xlsx").contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .size(1024L).ownerId("student-1").build();
        when(storageGrpcClient.getFilesByIds(List.of("file-1"))).thenReturn(List.of(file), List.of(file));
        String onlyActive = "<script>steal()</script><img src=x onerror=steal()>";

        assignmentSubmissionService.submit("assignment-1",
                SubmitAssignmentRequest.builder().textContent(onlyActive).fileIds(List.of("file-1")).build());
        AssignmentSubmission saved = savedSubmission();
        assertThat(saved.getTextContent()).isNull();
        assertThat(saved.getFileIds()).containsExactly("file-1");
    }

    @Test
    void submit_checksAccessAndWindowBeforeInvalidContent() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        String onlyActive = "<script>steal()</script>";
        SubmitAssignmentRequest request = SubmitAssignmentRequest.builder().textContent(onlyActive).build();

        // Invalid text is reported only after access and window validation.
        Assignment assignment = textAssignment();
        stubFreshSubmitFlow(assignment);
        assertThatThrownBy(() -> assignmentSubmissionService.submit("assignment-1", request)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.METHOD_ARGUMENT_NOT_VALID));

        // Submission window closed
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-1", "student-1"))
                .thenReturn(List.of());
        assignment.setEndDate(new java.util.Date(System.currentTimeMillis() - 60_000));
        assertThatThrownBy(() -> assignmentSubmissionService.submit("assignment-1", request)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ASSIGNMENT_SUBMISSION_CLOSED));

        // Not allowed to access the roadmap at all
        assignment.setEndDate(null);
        RoadMap foreign = accessibleRoadmap("teacher-1", "someone-else");
        foreign.setId("roadmap-1");
        when(roadMapRepository.findByIdAndIsDeletedFalse("roadmap-1")).thenReturn(Optional.of(foreign));
        assertThatThrownBy(() -> assignmentSubmissionService.submit("assignment-1", request)).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isNotEqualTo(ErrorCode.METHOD_ARGUMENT_NOT_VALID));

        verify(assignmentSubmissionRepository, never()).save(any(AssignmentSubmission.class));
    }

    @Test
    void submitWithRedoRequirementSanitizesTheNewRoundOnly() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        Assignment assignment = textAssignment();
        assignment.setAllocationId("allocation-1");
        ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
        allocation.setId("allocation-1"); allocation.setRoadmapId("roadmap-1"); allocation.setRoadmapVersionId("current-v2");
        ClassActivityPlacement placement = ClassActivityPlacement.builder().id("placement-1").logicalActivityId("activity-1")
                .allocationId("allocation-1").assetId("assignment-1").assetType(RoadmapActivityAttachment.AssetType.ASSIGNMENT).active(true).build();
        AssignmentSubmission old = AssignmentSubmission.builder().assignmentId("assignment-1").studentId("student-1")
                .allocationId("allocation-1").logicalActivityId("activity-1")
                .submissionRound(1).textContent("<p onclick=\"x()\">Original answer</p>").submittedAt(new java.util.Date()).build();
        old.setId("submission-old");
        stubFreshSubmitFlow(assignment);
        when(allocations.requireLearnerActivity("allocation-1", null, RoadmapActivityAttachment.AssetType.ASSIGNMENT, "assignment-1", "student-1"))
                .thenReturn(new ClassRoadmapAllocationService.ActivityAccess(allocation, "activity-1", "placement-1", null));
        when(allocations.effectiveSchedule(allocation, null, "activity-1"))
                .thenReturn(new com.techmap.classes.ClassRoadmapAllocationDtos.EffectiveSchedule(null, null));
        when(redoRequirements.pending("allocation-1", "activity-1", "assignment-1", "student-1"))
                .thenReturn(LearningRedoRequirement.builder().id("redo-1").build());
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-1", "student-1"))
                .thenReturn(List.of(old));

        assignmentSubmissionService.submit("assignment-1",
                SubmitAssignmentRequest.builder().textContent("<p>Revised</p><script>x()</script>").build());

        AssignmentSubmission saved = savedSubmission();
        assertThat(saved.getSubmissionRound()).isEqualTo(2);
        assertThat(saved.getTextContent()).isEqualTo("<p>Revised</p>");
        assertThat(old.getTextContent()).isEqualTo("<p onclick=\"x()\">Original answer</p>"); // earlier round is not rewritten
    }

    @Test
    void getMySubmission_returnsSanitizedTextForARowStoredBeforeSanitizingWithoutChangingIt() {
        authenticate("student-1", "Student One", "ROLE_STUDENT");
        stubFreshSubmitFlow(textAssignment());
        String stored = "<p>Bài cũ</p><img src=x onerror=alert(1)><script>steal()</script>";
        AssignmentSubmission legacy = AssignmentSubmission.builder().assignmentId("assignment-1").roadmapId("roadmap-1")
                .studentId("student-1").studentName("Student One").textContent(stored).status(ESubmissionStatus.PENDING).build();
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc("assignment-1", "student-1"))
                .thenReturn(List.of(legacy));

        AssignmentSubmissionResponse result = assignmentSubmissionService.getMySubmission("assignment-1");

        assertThat(result.getTextContent()).isEqualTo("<p>Bài cũ</p>");
        assertThat(legacy.getTextContent()).isEqualTo(stored);
        verify(assignmentSubmissionRepository, never()).save(any(AssignmentSubmission.class));
        verify(mongoTemplate, never()).save(any());
    }

    @Test
    void getSubmissions_returnsSanitizedTextForTeachersAndKeepsMissingTextNull() {
        authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");
        Assignment assignment = textAssignment();
        assignment.setTeacherId("teacher-1");
        stubFreshSubmitFlow(assignment);
        AssignmentSubmission hostile = AssignmentSubmission.builder().assignmentId("assignment-1").studentId("student-1")
                .textContent("<img src=x onerror=alert(1)><p onclick=\"x()\">Chào</p>").status(ESubmissionStatus.PENDING).build();
        AssignmentSubmission fileOnly = AssignmentSubmission.builder().assignmentId("assignment-1").studentId("student-2")
                .status(ESubmissionStatus.PENDING).build();
        when(assignmentSubmissionRepository.findByAssignmentIdAndIsDeletedFalse(org.mockito.ArgumentMatchers.eq("assignment-1"), any()))
                .thenReturn(new PageImpl<>(List.of(hostile, fileOnly)));

        var result = assignmentSubmissionService.getSubmissions("assignment-1", 1, 10);

        assertThat(result.getData().get(0).getTextContent()).isEqualTo("<p>Chào</p>");
        assertThat(result.getData().get(1).getTextContent()).isNull();
        assertThat(hostile.getTextContent()).contains("onerror"); // reads never rewrite storage
        verify(assignmentSubmissionRepository, never()).save(any(AssignmentSubmission.class));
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
