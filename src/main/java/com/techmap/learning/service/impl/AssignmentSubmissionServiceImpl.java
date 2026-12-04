package com.techmap.learning.service.impl;

import com.techmap.learning.dto.request.assignment.GradeSubmissionRequest;
import com.techmap.learning.dto.request.assignment.SubmitAssignmentRequest;
import com.techmap.learning.dto.response.assignment.AssignmentSubmissionFileResponse;
import com.techmap.learning.dto.response.assignment.AssignmentSubmissionResponse;
import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.enums.ESubmissionStatus;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.learning.mapper.AssignmentSubmissionMapper;
import com.techmap.learning.repository.impl.AssignmentRepository;
import com.techmap.learning.repository.impl.AssignmentSubmissionRepository;
import com.memap.grpc.profile.UserProfileData;
import com.techmap.learning.service.IAssignmentSubmissionService;
import com.techmap.learning.service.AssignmentReviewNotificationOutbox;
import com.techmap.learning.service.LearningRedoRequirementService;
import com.techmap.learning.service.SubmissionTextPolicy;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassActivityPlacement;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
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
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional
public class AssignmentSubmissionServiceImpl implements IAssignmentSubmissionService {

        private static final long MAX_ASSIGNMENT_FILE_BYTES = 10L * 1024 * 1024;
        private static final java.util.Set<String> DOCUMENT_MIME_TYPES = java.util.Set.of(
                "application/pdf", "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/zip", "application/x-zip-compressed", "application/x-7z-compressed",
                "application/vnd.rar", "application/x-rar-compressed", "application/gzip", "application/x-tar",
                "application/octet-stream");
        private static final java.util.Set<String> SUBMISSION_EXTENSIONS = java.util.Set.of(
                ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".zip", ".7z", ".rar", ".tar", ".gz",
                ".txt", ".md", ".py", ".java", ".js", ".jsx", ".ts", ".tsx", ".c", ".h", ".cpp",
                ".hpp", ".cs", ".go", ".rs", ".php", ".html", ".css", ".json", ".xml", ".sql",
                ".sh", ".yml", ".yaml");

        AssignmentRepository assignmentRepository;
        AssignmentSubmissionRepository assignmentSubmissionRepository;
        AssignmentSubmissionMapper assignmentSubmissionMapper;
        RoadMapRepository roadMapRepository;
        IStorageGrpcClient storageGrpcClient;
        IProfileGrpcClient profileGrpcClient;
        ClassRoadmapAllocationService allocations;
        MongoTemplate mongoTemplate;
        LearningRedoRequirementService redoRequirements;
        SubmissionTextPolicy textPolicy;

        @Override
        public AssignmentSubmissionResponse submit(String assignmentId, SubmitAssignmentRequest request) {
                // Client-controlled size is rejected before any lookup or write.
                textPolicy.requireWithinLimit(request.getTextContent());
                Assignment assignment = assignmentRepository.findByIdAndIsDeletedFalse(assignmentId)
                                .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND));

                String studentId = AuthenticationUtil.getUserIdFromToken();
                com.techmap.classes.ClassRoadmapAllocation allocation = null;
                String targetAllocationId = assignment.getAllocationId() != null ? assignment.getAllocationId() : request.getAllocationId();
                if (assignment.getAllocationId() != null && request.getAllocationId() != null && !Objects.equals(assignment.getAllocationId(), request.getAllocationId()))
                        throw new AppException(ErrorCode.FORBIDDEN);
                boolean legacy = assignment.getAllocationId() != null && assignment.getRoadmapVersionId() != null;
                var access = targetAllocationId == null || legacy ? null : assignmentAccess(targetAllocationId, request.getLogicalActivityId(), assignmentId, studentId);
                if (targetAllocationId == null) ensureRoadmapAccess(assignment.getRoadmapId());
                else allocation = legacy ? allocations.requireLearnerAllocationForRoadmap(targetAllocationId, assignment.getRoadmapId(), studentId) : access.allocation();
                String targetRoadmapId = allocation == null ? assignment.getRoadmapId() : allocation.getRoadmapId();
                if ((allocation == null || legacy) && !assignment.isVisible()) {
                        throw new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND);
                }
                ActivityIdentity activityIdentity = access == null ? resolveActivityIdentity(assignment)
                        : new ActivityIdentity(access.logicalActivityId(), access.placementId());
                var redo = targetAllocationId == null ? null : redoRequirements.pending(
                                targetAllocationId, activityIdentity.logicalActivityId(), assignmentId, studentId);
                List<AssignmentSubmission> previousSubmissions = assignmentSubmissionRepository
                                .findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc(assignmentId, studentId).stream()
                                .filter(item -> Objects.equals(targetAllocationId, item.getAllocationId())
                                        && (legacy || access == null || Objects.equals(access.logicalActivityId(), item.getLogicalActivityId()))).toList();
                AssignmentSubmission latestSubmission = previousSubmissions.isEmpty() ? null : previousSubmissions.get(0);
                boolean startingRedo = redo != null;
                boolean newRound = startingRedo || latestSubmission == null || latestSubmission.getSubmittedAt() != null
                                || latestSubmission.getStatus() == ESubmissionStatus.GRADED;
                AssignmentSubmission submission = newRound
                                ? AssignmentSubmission.builder()
                                                .assignmentId(assignmentId)
                                                .roadmapId(targetRoadmapId)
                                                .allocationId(targetAllocationId)
                                                .roadmapVersionId(assignment.getRoadmapVersionId() != null ? assignment.getRoadmapVersionId()
                                                        : allocation == null ? null : allocation.getRoadmapVersionId())
                                                .assetId(assignment.getId())
                                                .logicalActivityId(activityIdentity.logicalActivityId())
                                                .placementId(activityIdentity.placementId())
                                                .assignmentTitleSnapshot(assignment.getTitle())
                                                .assignmentDescriptionSnapshot(assignment.getDescription())
                                                .assignmentTypeSnapshot(assignment.getType() == null ? null : assignment.getType().name())
                                                .assignmentFileUrlSnapshot(assignment.getFileUrl())
                                                .studentId(studentId)
                                                .studentName(AuthenticationUtil.getUserNameFromToken())
                                                .submissionRound(previousSubmissions.stream().map(AssignmentSubmission::getSubmissionRound)
                                                        .filter(Objects::nonNull).mapToInt(Integer::intValue).max().orElse(0) + 1)
                                                .redoRequirementId(redo == null ? null : redo.getId())
                                                .build()
                                : latestSubmission != null
                                ? latestSubmission : AssignmentSubmission.builder()
                                                .assignmentId(assignmentId)
                                                .roadmapId(targetRoadmapId)
                                                .allocationId(targetAllocationId)
                                                .roadmapVersionId(assignment.getRoadmapVersionId() != null ? assignment.getRoadmapVersionId()
                                                        : allocation == null ? null : allocation.getRoadmapVersionId())
                                                .assetId(assignment.getId())
                                                .logicalActivityId(activityIdentity.logicalActivityId())
                                                .placementId(activityIdentity.placementId())
                                                .assignmentTitleSnapshot(assignment.getTitle())
                                                .assignmentDescriptionSnapshot(assignment.getDescription())
                                                .assignmentTypeSnapshot(assignment.getType() == null ? null : assignment.getType().name())
                                                .assignmentFileUrlSnapshot(assignment.getFileUrl())
                                                .studentId(studentId)
                                                .studentName(AuthenticationUtil.getUserNameFromToken())
                                                .build();

                if (allocation != null && assignment.getRoadmapVersionId() != null
                        && !Objects.equals(allocation.getRoadmapVersionId(), assignment.getRoadmapVersionId())) {
                        allocations.requireHistoricalLearnerVersion(assignment.getAllocationId(), assignment.getRoadmapId(),
                                        assignment.getRoadmapVersionId(), studentId);
                        if (submission.getId() == null || submission.getSubmittedAt() != null) {
                                throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
                        }
                }
                if (!newRound && (submission.getSubmittedAt() != null || submission.getStatus() == ESubmissionStatus.GRADED)) {
                        throw new AppException(ErrorCode.ASSIGNMENT_SUBMISSION_NOT_FOUND);
                }
                if (allocation == null || legacy) ensureSubmissionWindowOpen(assignment);

                List<String> submittedFileIds = normalizeFileIds(request.getFileIds());
                validateSubmissionPayload(assignment, request, submittedFileIds, studentId);

                submission.setRoadmapId(targetRoadmapId);
                submission.setAllocationId(targetAllocationId);
                submission.setRoadmapVersionId(assignment.getRoadmapVersionId() != null ? assignment.getRoadmapVersionId()
                        : allocation == null ? null : allocation.getRoadmapVersionId());
                submission.setStudentName(AuthenticationUtil.getUserNameFromToken());
                // After the access, version, duplicate and window checks above, so their errors keep priority over content errors.
                submission.setTextContent(textPolicy.sanitizeForStorage(request.getTextContent(), !submittedFileIds.isEmpty()));
                submission.setFileIds(submittedFileIds);
                submission.setStatus(ESubmissionStatus.PENDING);
                submission.setGrade(null);
                submission.setFeedback(null);
                submission.setSubmittedAt(new Date());
                if (allocation != null && !legacy) {
                        var schedule = allocations.effectiveSchedule(allocation, access.nodeId(), access.logicalActivityId());
                        submission.setEffectiveDeadlineAt(schedule.deadlineAt());
                        submission.setLate(schedule.deadlineAt() != null && submission.getSubmittedAt().toInstant().isAfter(schedule.deadlineAt()));
                }

                AssignmentSubmission saved = assignmentSubmissionRepository.save(submission);
                redoRequirements.complete(saved.getRedoRequirementId(), saved.getId());
                return buildSubmissionResponse(saved, false);
        }

        /** Allow an existing unsubmitted round to finish after its class-only placement is removed. */
        ClassRoadmapAllocationService.ActivityAccess assignmentAccess(String allocationId, String logicalId, String assignmentId, String studentId) {
                try {
                        return allocations.requireLearnerActivity(allocationId, logicalId, RoadmapActivityAttachment.AssetType.ASSIGNMENT, assignmentId, studentId);
                } catch (AppException denied) {
                        if (logicalId == null || logicalId.isBlank()) throw denied;
                        var allocation = allocations.requireLearnerAllocation(allocationId, studentId);
                        var placement = mongoTemplate.findOne(Query.query(Criteria.where("allocationId").is(allocationId)
                                .and("logicalActivityId").is(logicalId).and("assetType").is(RoadmapActivityAttachment.AssetType.ASSIGNMENT)
                                .and("assetId").is(assignmentId).and("scope").is(RoadmapActivityAttachment.Scope.ROADMAP)
                                .and("active").is(false).and("overridesSharedActivity").ne(true)), ClassActivityPlacement.class);
                        if (placement == null) throw denied;
                        var latest = assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc(assignmentId, studentId)
                                .stream().filter(submission -> Objects.equals(allocationId, submission.getAllocationId())
                                        && Objects.equals(logicalId, submission.getLogicalActivityId())
                                        && Objects.equals(placement.getId(), submission.getPlacementId()) && !Boolean.TRUE.equals(submission.getIsDeleted()))
                                .findFirst().orElse(null);
                        if (latest == null || latest.getSubmittedAt() != null || latest.getStatus() != ESubmissionStatus.PENDING) throw denied;
                        return new ClassRoadmapAllocationService.ActivityAccess(allocation, logicalId, placement.getId(), null);
                }
        }

        private ActivityIdentity resolveActivityIdentity(Assignment assignment) {
                if (assignment.getAllocationId() != null) {
                        ClassActivityPlacement placement = mongoTemplate.findOne(Query.query(Criteria.where("allocationId").is(assignment.getAllocationId())
                                .and("assetId").is(assignment.getId()).and("assetType").is(RoadmapActivityAttachment.AssetType.ASSIGNMENT)
                                .and("active").is(true)), ClassActivityPlacement.class);
                        if (placement != null) return new ActivityIdentity(placement.getLogicalActivityId(), placement.getId());
                }
                RoadmapPublishedCurrent published = mongoTemplate.findById(assignment.getRoadmapId(), RoadmapPublishedCurrent.class);
                if (published == null || published.getAttachments() == null) return new ActivityIdentity(null, null);
                return published.getAttachments().stream()
                        .filter(attachment -> attachment.getAssetType() == RoadmapActivityAttachment.AssetType.ASSIGNMENT
                                && assignment.getId().equals(attachment.getAssetId()))
                        .findFirst().map(attachment -> new ActivityIdentity(attachment.getLogicalActivityId(), null))
                        .orElseGet(() -> new ActivityIdentity(null, null));
        }

        private record ActivityIdentity(String logicalActivityId, String placementId) { }

        private void validateSubmissionPayload(Assignment assignment, SubmitAssignmentRequest request,
                        List<String> fileIds, String studentId) {
                if (assignment.getType() == null) return; // Preserve legacy assignments with no recorded type.
                if (assignment.getType() == EAssignmentType.TEXT_SUBMISSION) {
                        if (request.getTextContent() == null || request.getTextContent().isBlank() || !fileIds.isEmpty())
                                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
                        return;
                }
                if (fileIds.isEmpty()) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
                List<AssignmentSubmissionFileResponse> files = storageGrpcClient.getFilesByIds(fileIds);
                if (files.size() != fileIds.size()) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
                for (AssignmentSubmissionFileResponse file : files) {
                        String name = file.getOriginalName() == null ? "" : file.getOriginalName().toLowerCase(Locale.ROOT);
                        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
                        int extensionIndex = name.lastIndexOf('.');
                        String extension = extensionIndex < 0 ? "" : name.substring(extensionIndex);
                        if (!studentId.equals(file.getOwnerId()) || file.getSize() == null || file.getSize() <= 0
                                || file.getSize() > MAX_ASSIGNMENT_FILE_BYTES || !SUBMISSION_EXTENSIONS.contains(extension)
                                || !isAllowedSubmissionMime(extension, contentType)) {
                                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
                        }
                }
        }

        private boolean isAllowedSubmissionMime(String extension, String contentType) {
                if (extension.equals(".pdf")) return contentType.equals("application/pdf");
                if (extension.equals(".doc")) return contentType.equals("application/msword") || contentType.equals("application/octet-stream");
                if (extension.equals(".docx")) return contentType.equals("application/vnd.openxmlformats-officedocument.wordprocessingml.document") || contentType.equals("application/octet-stream");
                if (extension.equals(".xls")) return contentType.equals("application/vnd.ms-excel") || contentType.equals("application/octet-stream");
                if (extension.equals(".xlsx")) return contentType.equals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet") || contentType.equals("application/octet-stream");
                if (java.util.Set.of(".zip", ".7z", ".rar", ".tar", ".gz").contains(extension)) return DOCUMENT_MIME_TYPES.contains(contentType);
                return contentType.startsWith("text/") || contentType.equals("application/json")
                        || contentType.equals("application/xml") || contentType.equals("application/javascript")
                        || contentType.equals("text/javascript") || contentType.equals("application/octet-stream");
        }

        @Override
        @Transactional(readOnly = true)
        public PageResponse<AssignmentSubmissionResponse> getSubmissions(String assignmentId, int page, int size) {
                return getSubmissions(assignmentId, page, size, null, null);
        }

        @Override
        @Transactional(readOnly = true)
        public PageResponse<AssignmentSubmissionResponse> getSubmissions(String assignmentId, int page, int size, String allocationId, String logicalActivityId) {
                Assignment assignment = assignmentRepository.findByIdAndIsDeletedFalse(assignmentId)
                                .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND));

                String currentUserId = AuthenticationUtil.getUserIdFromToken();
                String targetAllocation = allocationId != null ? allocationId : assignment.getAllocationId();
                if (targetAllocation != null) allocations.requireTeacherAllocation(targetAllocation, currentUserId);
                else if (!Objects.equals(assignment.getTeacherId(), currentUserId)) {
                        throw new AppException(ErrorCode.FORBIDDEN);
                }

                Pageable pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "submittedAt"));
                Page<AssignmentSubmission> submissionsPage;
                if (targetAllocation == null) submissionsPage = assignmentSubmissionRepository.findByAssignmentIdAndIsDeletedFalse(assignmentId, pageable);
                else {
                        Query query = Query.query(Criteria.where("assignmentId").is(assignmentId).and("allocationId").is(targetAllocation)
                                .and("logicalActivityId").is(logicalActivityId).and("isDeleted").is(false));
                        long total = mongoTemplate.count(query, AssignmentSubmission.class);
                        submissionsPage = new org.springframework.data.domain.PageImpl<>(mongoTemplate.find(query.with(pageable), AssignmentSubmission.class), pageable, total);
                }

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
                AssignmentSubmission submission = assignmentSubmissionRepository.findById(subId)
                                .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_SUBMISSION_NOT_FOUND));

                if (Boolean.TRUE.equals(submission.getIsDeleted())
                                || !Objects.equals(submission.getAssignmentId(), assignmentId)) {
                        throw new AppException(ErrorCode.ASSIGNMENT_SUBMISSION_NOT_FOUND);
                }

                if (submission.getAllocationId() != null) allocations.requireTeacherAllocation(submission.getAllocationId(), currentUserId);
                else if (!Objects.equals(assignment.getTeacherId(), currentUserId)) throw new AppException(ErrorCode.FORBIDDEN);

                if (submission.getAllocationId() == null) ensureGradingWindowOpen(assignment);

                boolean reviewChanged = submission.getStatus() != ESubmissionStatus.GRADED
                                || !Objects.equals(submission.getGrade(), request.grade())
                                || !Objects.equals(submission.getFeedback(), request.feedback());
                submission.setGrade(request.grade());
                submission.setFeedback(request.feedback());
                submission.setStatus(ESubmissionStatus.GRADED);

                AssignmentSubmission saved = assignmentSubmissionRepository.save(submission);
                if (reviewChanged) {
                        String roadmapId = saved.getRoadmapId() != null ? saved.getRoadmapId() : assignment.getRoadmapId();
                        mongoTemplate.insert(AssignmentReviewNotificationOutbox.Entry.from(saved, roadmapId));
                }
                return buildSubmissionResponse(saved, true);
        }

        @Override
        @Transactional(readOnly = true)
        public AssignmentSubmissionResponse getMySubmission(String assignmentId) {
                return getMySubmission(assignmentId, null);
        }

        @Override
        @Transactional(readOnly = true)
        public AssignmentSubmissionResponse getMySubmission(String assignmentId, String requestedAllocationId) {
                return getMySubmission(assignmentId, requestedAllocationId, null);
        }

        @Override
        @Transactional(readOnly = true)
        public AssignmentSubmissionResponse getMySubmission(String assignmentId, String requestedAllocationId, String logicalActivityId) {
                Assignment assignment = assignmentRepository.findByIdAndIsDeletedFalse(assignmentId)
                                .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND));

                String studentId = AuthenticationUtil.getUserIdFromToken();
                String targetAllocationId = assignment.getAllocationId() != null ? assignment.getAllocationId() : requestedAllocationId;
                if (assignment.getAllocationId() != null && requestedAllocationId != null && !Objects.equals(assignment.getAllocationId(), requestedAllocationId))
                        throw new AppException(ErrorCode.FORBIDDEN);
                if (targetAllocationId == null) ensureRoadmapAccess(assignment.getRoadmapId());
                else allocations.requireLearnerAllocation(targetAllocationId, studentId);

                String resolvedLogicalId = logicalActivityId;
                if (targetAllocationId != null && logicalActivityId == null && assignment.getAllocationId() == null)
                        resolvedLogicalId = allocations.requireLearnerActivity(targetAllocationId, null, RoadmapActivityAttachment.AssetType.ASSIGNMENT, assignmentId, studentId).logicalActivityId();
                String resultLogicalId = resolvedLogicalId;
                boolean legacyScope = assignment.getAllocationId() != null && assignment.getRoadmapVersionId() != null;

                AssignmentSubmission submission = assignmentSubmissionRepository
                                .findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc(assignmentId, studentId).stream()
                                .filter(item -> Objects.equals(targetAllocationId, item.getAllocationId())
                                        && (targetAllocationId == null || legacyScope || Objects.equals(resultLogicalId, item.getLogicalActivityId())))
                                .findFirst().orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_SUBMISSION_NOT_FOUND));
                if (targetAllocationId != null) {
                        allocations.requireHistoricalLearnerVersion(targetAllocationId, submission.getRoadmapId(),
                                        submission.getRoadmapVersionId(), studentId);
                }

                return buildSubmissionResponse(submission, false);
        }

        private AssignmentSubmissionResponse buildSubmissionResponse(AssignmentSubmission submission, boolean showGrade) {
                return buildSubmissionResponse(
                                submission,
                                getFilesById(normalizeFileIds(submission.getFileIds())),
                                getStudentProfiles(Collections.singletonList(submission.getStudentId()), List.of(submission)),
                                showGrade);
        }

        private AssignmentSubmissionResponse buildSubmissionResponse(AssignmentSubmission submission,
                        Map<String, AssignmentSubmissionFileResponse> filesById,
                        Map<String, UserProfileInfo> studentProfiles,
                        boolean showGrade) {
                AssignmentSubmissionResponse response = assignmentSubmissionMapper
                                .toAssignmentSubmissionResponse(submission);
                // Single read path for every submission response; also cleans rows stored before sanitizing existed.
                // The stored entity is never modified by a read.
                response.setTextContent(textPolicy.sanitizeForResponse(submission.getTextContent()));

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
                if ((response.getStudentProfile().getDisplayName() == null
                                || response.getStudentProfile().getDisplayName().isBlank())
                                && response.getStudentName() != null && !response.getStudentName().isBlank()) {
                        response.getStudentProfile().setDisplayName(response.getStudentName());
                }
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
                if (roadmapId == null) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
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
