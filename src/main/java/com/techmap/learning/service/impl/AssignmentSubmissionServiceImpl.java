package com.techmap.learning.service.impl;

import com.techmap.learning.dto.request.assignment.GradeSubmissionRequest;
import com.techmap.learning.dto.request.assignment.SubmitAssignmentRequest;
import com.techmap.learning.dto.response.assignment.AssignmentSubmissionFileResponse;
import com.techmap.learning.dto.response.assignment.AssignmentSubmissionResponse;
import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.enums.ESubmissionStatus;
import com.techmap.learning.mapper.AssignmentSubmissionMapper;
import com.techmap.learning.repository.impl.AssignmentRepository;
import com.techmap.learning.repository.impl.AssignmentSubmissionRepository;
import com.memap.grpc.profile.UserProfileData;
import com.techmap.learning.service.IAssignmentSubmissionService;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.dto.response.interaction.UserProfileInfo;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.roadmap.grpc.client.IStorageGrpcClient;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional
public class AssignmentSubmissionServiceImpl implements IAssignmentSubmissionService {

        AssignmentRepository assignmentRepository;
        AssignmentSubmissionRepository assignmentSubmissionRepository;
        AssignmentSubmissionMapper assignmentSubmissionMapper;
        RoadMapRepository roadMapRepository;
        IStorageGrpcClient storageGrpcClient;
        IProfileGrpcClient profileGrpcClient;
        com.techmap.classes.AllocationLearningAccess allocationAccess;

        @Override
        public AssignmentSubmissionResponse submit(String assignmentId, SubmitAssignmentRequest request) {
                Assignment assignment = assignmentRepository.findByIdAndIsDeletedFalse(assignmentId)
                                .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND));

                ensureRoadmapAccess(assignment.getRoadmapId());
                if (!assignment.isVisible()) {
                        throw new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND);
                }
                ensureSubmissionWindowOpen(assignment);

                return saveSubmission(assignment, request, null);
        }

        @Transactional
        public AssignmentSubmissionResponse submitScoped(com.techmap.learning.entity.LearningScope scope, SubmitAssignmentRequest request) {
                String userId = AuthenticationUtil.getUserIdFromToken();
                return saveSubmission(allocationAccess.assignment(scope, userId, true), request, scope);
        }

        private AssignmentSubmissionResponse saveSubmission(Assignment assignment, SubmitAssignmentRequest request,
                        com.techmap.learning.entity.LearningScope scope) {
                String assignmentId = assignment.getId();

                String studentId = AuthenticationUtil.getUserIdFromToken();
                AssignmentSubmission submission = assignmentSubmissionRepository
                                .findByAssignmentIdAndStudentId(assignmentId, studentId)
                                .orElseGet(() -> AssignmentSubmission.builder()
                                                .assignmentId(assignmentId)
                                                .roadmapId(assignment.getRoadmapId())
                                                .studentId(studentId)
                                                .studentName(AuthenticationUtil.getUserNameFromToken())
                                                .build());

                submission.setRoadmapId(assignment.getRoadmapId());
                submission.setStudentName(AuthenticationUtil.getUserNameFromToken());
                submission.setTextContent(request.getTextContent());
                submission.setFileIds(normalizeFileIds(request.getFileIds()));
                submission.setStatus(ESubmissionStatus.PENDING);
                submission.setGrade(null);
                submission.setFeedback(null);
                submission.setSubmittedAt(new Date());
                submission.setScope(scope);
                if (scope != null) {
                        var deadline = allocationAccess.deadline(scope, null, studentId);
                        submission.setEffectiveDeadline(deadline);
                        submission.setLate(deadline != null && submission.getSubmittedAt().toInstant().isAfter(deadline));
                }

                return buildSubmissionResponse(assignmentSubmissionRepository.save(submission), false);
        }

        @Override
        @Transactional(readOnly = true)
        public PageResponse<AssignmentSubmissionResponse> getSubmissions(String assignmentId, int page, int size) {
                Assignment assignment = assignmentRepository.findByIdAndIsDeletedFalse(assignmentId)
                                .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND));

                String currentUserId = AuthenticationUtil.getUserIdFromToken();
                if (!Objects.equals(assignment.getTeacherId(), currentUserId)) {
                        throw new AppException(ErrorCode.FORBIDDEN);
                }

                Pageable pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "submittedAt"));
                Page<AssignmentSubmission> submissionsPage = assignmentSubmissionRepository
                                .findByAssignmentIdAndIsDeletedFalse(assignmentId, pageable);

                Map<String, AssignmentSubmissionFileResponse> filesById = getFilesById(
                                submissionsPage.getContent().stream()
                                                .flatMap(submission -> normalizeFileIds(submission.getFileIds())
                                                                .stream())
                                                .toList());
                Map<String, UserProfileInfo> studentProfiles = getStudentProfiles(
                                submissionsPage.getContent().stream()
                                                .map(AssignmentSubmission::getStudentId)
                                                .toList(),
                                submissionsPage.getContent());

                return PageResponse.<AssignmentSubmissionResponse>builder()
                                .data(submissionsPage.getContent().stream()
                                                .map(submission -> buildSubmissionResponse(submission, filesById,
                                                                studentProfiles, true))
                                                .toList())
                                .currentPage(page)
                                .pageSize(size)
                                .totalPages(submissionsPage.getTotalPages())
                                .totalElements(submissionsPage.getTotalElements())
                                .build();
        }

        @Override
        public AssignmentSubmissionResponse gradeSubmission(String assignmentId, String subId,
                        GradeSubmissionRequest request) {
                Assignment assignment = assignmentRepository.findByIdAndIsDeletedFalse(assignmentId)
                                .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND));

                String currentUserId = AuthenticationUtil.getUserIdFromToken();
                if (!Objects.equals(assignment.getTeacherId(), currentUserId)) {
                        throw new AppException(ErrorCode.FORBIDDEN);
                }

                AssignmentSubmission submission = assignmentSubmissionRepository.findById(subId)
                                .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_SUBMISSION_NOT_FOUND));

                if (Boolean.TRUE.equals(submission.getIsDeleted())
                                || !Objects.equals(submission.getAssignmentId(), assignmentId)) {
                        throw new AppException(ErrorCode.ASSIGNMENT_SUBMISSION_NOT_FOUND);
                }

                ensureGradingWindowOpen(assignment);

                submission.setGrade(request.grade());
                submission.setFeedback(request.feedback());
                submission.setStatus(ESubmissionStatus.GRADED);

                return buildSubmissionResponse(assignmentSubmissionRepository.save(submission), true);
        }

        @Override
        @Transactional(readOnly = true)
        public AssignmentSubmissionResponse getMySubmission(String assignmentId) {
                Assignment assignment = assignmentRepository.findByIdAndIsDeletedFalse(assignmentId)
                                .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND));

                ensureRoadmapAccess(assignment.getRoadmapId());
                String studentId = AuthenticationUtil.getUserIdFromToken();

                AssignmentSubmission submission = assignmentSubmissionRepository
                                .findByAssignmentIdAndStudentId(assignmentId, studentId)
                                .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_SUBMISSION_NOT_FOUND));

                return buildSubmissionResponse(submission, false);
        }

        private AssignmentSubmissionResponse buildSubmissionResponse(AssignmentSubmission submission, boolean showGrade) {
                return buildSubmissionResponse(
                                submission,
                                getFilesById(normalizeFileIds(submission.getFileIds())),
                                getStudentProfiles(List.of(submission.getStudentId()), List.of(submission)),
                                showGrade);
        }

        public AssignmentSubmissionResponse getScoped(com.techmap.learning.entity.LearningScope scope) {
                String userId = AuthenticationUtil.getUserIdFromToken();
                allocationAccess.assignment(scope, userId, false);
                var submission = assignmentSubmissionRepository.findByAssignmentIdAndStudentId(scope.instanceId(), userId)
                        .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_SUBMISSION_NOT_FOUND));
                return buildSubmissionResponse(submission, true);
        }

        public List<AssignmentSubmissionResponse> scopedSubmissions(com.techmap.learning.entity.LearningScope scope) {
                String userId = AuthenticationUtil.getUserIdFromToken();
                allocationAccess.owner(scope, userId);
                allocationAccess.assignment(scope, userId, false);
                return assignmentSubmissionRepository.findByAssignmentIdAndIsDeletedFalse(scope.instanceId(), Pageable.unpaged())
                        .stream().map(s -> buildSubmissionResponse(s, true)).toList();
        }

        public AssignmentSubmissionResponse gradeScoped(com.techmap.learning.entity.LearningScope scope, String submissionId,
                                                       GradeSubmissionRequest request) {
                String userId = AuthenticationUtil.getUserIdFromToken();
                allocationAccess.owner(scope, userId);
                allocationAccess.assignment(scope, userId, false);
                var submission = assignmentSubmissionRepository.findById(submissionId)
                        .filter(s -> !Boolean.TRUE.equals(s.getIsDeleted()) && scope.equals(s.getScope()))
                        .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_SUBMISSION_NOT_FOUND));
                submission.setGrade(request.grade()); submission.setFeedback(request.feedback());
                submission.setStatus(ESubmissionStatus.GRADED);
                return buildSubmissionResponse(assignmentSubmissionRepository.save(submission), true);
        }

        public AssignmentSubmissionResponse rejectScoped(com.techmap.learning.entity.LearningScope scope, String submissionId, String feedback) {
                String userId = AuthenticationUtil.getUserIdFromToken();
                allocationAccess.owner(scope, userId); allocationAccess.assignment(scope, userId, false);
                var submission = assignmentSubmissionRepository.findById(submissionId)
                        .filter(s -> !Boolean.TRUE.equals(s.getIsDeleted()) && scope.equals(s.getScope()))
                        .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_SUBMISSION_NOT_FOUND));
                submission.setStatus(ESubmissionStatus.REJECTED); submission.setGrade(null); submission.setFeedback(feedback);
                return buildSubmissionResponse(assignmentSubmissionRepository.save(submission), true);
        }

        private AssignmentSubmissionResponse buildSubmissionResponse(AssignmentSubmission submission,
                        Map<String, AssignmentSubmissionFileResponse> filesById,
                        Map<String, UserProfileInfo> studentProfiles,
                        boolean showGrade) {
                AssignmentSubmissionResponse response = assignmentSubmissionMapper
                                .toAssignmentSubmissionResponse(submission);
                response.setScope(submission.getScope()); response.setLate(submission.getLate());
                response.setEffectiveDeadline(submission.getEffectiveDeadline());

                List<String> normalizedFileIds = normalizeFileIds(submission.getFileIds());
                response.setFiles(normalizedFileIds.stream()
                                .map(filesById::get)
                                .filter(Objects::nonNull)
                                .toList());
                if (!showGrade) {
                        response.setGrade(null);
                }
                response.setStudentProfile(studentProfiles.getOrDefault(
                                submission.getStudentId(),
                                buildFallbackStudentProfile(submission)));
                return response;
        }

        private void ensureSubmissionWindowOpen(Assignment assignment) {
                Date now = new Date();
                if (assignment.getStartDate() != null && assignment.getStartDate().after(now)) {
                        throw new AppException(ErrorCode.ASSIGNMENT_NOT_OPEN);
                }
                if (assignment.getEndDate() != null && assignment.getEndDate().before(now)) {
                        throw new AppException(ErrorCode.ASSIGNMENT_SUBMISSION_CLOSED);
                }
        }

        private void ensureGradingWindowOpen(Assignment assignment) {
                Date now = new Date();
                if (assignment.getEndDate() == null || !assignment.getEndDate().before(now)) {
                        throw new AppException(ErrorCode.ASSIGNMENT_GRADING_NOT_OPEN);
                }
        }

        private Map<String, AssignmentSubmissionFileResponse> getFilesById(List<String> fileIds) {
                List<String> normalizedFileIds = normalizeFileIds(fileIds);
                if (normalizedFileIds.isEmpty()) {
                        return Collections.emptyMap();
                }

                List<AssignmentSubmissionFileResponse> resolvedFiles = storageGrpcClient
                                .getFilesByIds(normalizedFileIds);
                if (resolvedFiles == null || resolvedFiles.isEmpty()) {
                        return Collections.emptyMap();
                }

                return resolvedFiles.stream()
                                .filter(Objects::nonNull)
                                .filter(file -> file.getFileId() != null && !file.getFileId().isBlank())
                                .collect(Collectors.toMap(
                                                AssignmentSubmissionFileResponse::getFileId,
                                                Function.identity(),
                                                (existing, replacement) -> existing,
                                                LinkedHashMap::new));
        }

        private Map<String, UserProfileInfo> getStudentProfiles(List<String> studentIds,
                        List<AssignmentSubmission> submissions) {
                List<String> validStudentIds = studentIds.stream()
                                .filter(Objects::nonNull)
                                .map(String::trim)
                                .filter(id -> !id.isEmpty())
                                .distinct()
                                .toList();

                if (validStudentIds.isEmpty()) {
                        return Collections.emptyMap();
                }

                Map<String, UserProfileData> resolvedProfiles = profileGrpcClient.getUserProfiles(validStudentIds);
                final Map<String, UserProfileData> profiles = resolvedProfiles != null
                                ? resolvedProfiles
                                : Collections.emptyMap();

                Map<String, AssignmentSubmission> submissionByStudentId = submissions.stream()
                                .filter(submission -> submission.getStudentId() != null)
                                .collect(Collectors.toMap(
                                                AssignmentSubmission::getStudentId,
                                                Function.identity(),
                                                (existing, replacement) -> existing,
                                                LinkedHashMap::new));

                return validStudentIds.stream().collect(Collectors.toMap(
                                Function.identity(),
                                studentId -> {
                                        UserProfileData profile = profiles.get(studentId);
                                        if (profile != null) {
                                                return UserProfileInfo.builder()
                                                                .userId(studentId)
                                                                .displayName(profile.getDisplayName())
                                                                .avatarUrl(profile.getAvatarUrl())
                                                                .build();
                                        }

                                        return buildFallbackStudentProfile(submissionByStudentId.get(studentId));
                                },
                                (existing, replacement) -> existing,
                                LinkedHashMap::new));
        }

        private UserProfileInfo buildFallbackStudentProfile(AssignmentSubmission submission) {
                if (submission == null) {
                        return UserProfileInfo.builder()
                                        .userId("")
                                        .displayName("")
                                        .avatarUrl("")
                                        .build();
                }

                return UserProfileInfo.builder()
                                .userId(submission.getStudentId() != null ? submission.getStudentId() : "")
                                .displayName(submission.getStudentName() != null ? submission.getStudentName() : "")
                                .avatarUrl("")
                                .build();
        }

        private List<String> normalizeFileIds(List<String> fileIds) {
                if (fileIds == null || fileIds.isEmpty()) {
                        return Collections.emptyList();
                }

                return fileIds.stream()
                                .filter(Objects::nonNull)
                                .map(String::trim)
                                .filter(fileId -> !fileId.isEmpty())
                                .distinct()
                                .toList();
        }

        private void ensureRoadmapAccess(String roadmapId) {
                RoadMap roadmap = roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)
                                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));

                String userId = AuthenticationUtil.getUserIdFromToken();
                if (Objects.equals(roadmap.getOwnerId(), userId)) {
                        return;
                }

                boolean hasViewAccess = roadmap.getPermissions() != null && roadmap.getPermissions().stream()
                                .filter(permission -> Objects.equals(permission.getUserId(), userId))
                                .map(RoadMapAccessPermission::getPermission)
                                .anyMatch(permission -> permission == ERoadMapPermission.VIEW
                                                || permission == ERoadMapPermission.EDIT
                                                || permission == ERoadMapPermission.OWNER);

                if (!hasViewAccess) {
                        throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
                }
        }
}
