package com.techmap.learning.service.impl;

import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.dto.request.DuplicateContentRequest;
import com.techmap.learning.dto.request.assignment.UpdateAssignmentFileUrlRequest;
import com.techmap.learning.dto.request.assignment.UpdateAssignmentRequest;
import com.techmap.learning.dto.response.assignment.AssignmentResponse;
import com.techmap.learning.entity.Assignment;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.learning.mapper.AssignmentMapper;
import com.techmap.learning.repository.impl.AssignmentRepository;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import com.techmap.learning.service.AssetDuplicateRequestService;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassRoadmapAllocationDtos.AllocationActivity;
import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.ClassActivityPlacementService;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional
public class AssignmentServiceImpl implements IAssignmentService {

  AssignmentRepository assignmentRepository;
  RoadMapRepository roadMapRepository;
  com.techmap.learning.repository.impl.AssignmentSubmissionRepository assignmentSubmissionRepository;
  AssignmentMapper assignmentMapper;
  ClassRoadmapAllocationService allocations;
  ClassActivityPlacementService classActivityPlacementService;
  RoadmapVersionService roadmapVersionService;
  RoadmapAssetMutationGuard assetMutationGuard;
  AssetDuplicateRequestService duplicateRequests;

  @Override
  public AssignmentResponse duplicateAssignment(String id, DuplicateContentRequest request) {
    Assignment source = getOwnedAssignment(id);
    String teacherId = AuthenticationUtil.getUserIdFromToken();
    if (request == null || !org.springframework.util.StringUtils.hasText(request.title())
        || !org.springframework.util.StringUtils.hasText(request.requestId())) {
      throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    }
    var reservation = duplicateRequests.reserve("ASSIGNMENT", id, teacherId, request.title().trim(), request.requestId());
    if (reservation.isReplay()) {
      Assignment existing = assignmentRepository.findById(reservation.existingAssetId())
          .orElseThrow(() -> new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID));
      return assignmentMapper.toAssignmentResponse(existing);
    }
    Assignment copy = Assignment.builder().title(request.title().trim()).description(source.getDescription())
        .type(source.getType()).teacherId(teacherId).libraryListed(false)
        .fileUrl(source.getFileUrl()).visible(false).build();
    Assignment saved = null;
    try {
      saved = assignmentRepository.save(copy);
      duplicateRequests.complete(reservation, saved.getId());
      return assignmentMapper.toAssignmentResponse(saved);
    } catch (RuntimeException failure) {
      if (saved != null && saved.getId() != null) assignmentRepository.deleteById(saved.getId());
      duplicateRequests.abandon(reservation);
      throw failure;
    }
  }

  @Override
  public AssignmentResponse createAssignment(String roadmapId, CreateAssignmentRequest request) {
    RoadMap roadmap = getEditableRoadmap(roadmapId);

    String teacherId = AuthenticationUtil.getUserIdFromToken();

    Assignment assignment = assignmentMapper.toAssignment(request);
    if (request.fileUrl() != null && !request.fileUrl().isBlank()) assignment.setFileUrl(request.fileUrl().trim());
    assignment.setRoadmapId(roadmap.getId());
    assignment.setTeacherId(teacherId);
    assignment.setLibraryListed(false);
    if (request.allocationId() != null && !request.allocationId().isBlank()) {
      ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(request.allocationId(), teacherId);
      if (!Objects.equals(allocation.getRoadmapId(), roadmap.getId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
      assignment.setAllocationId(allocation.getId());
      assignment.setRoadmapVersionId(allocation.getRoadmapVersionId());
    }

    Assignment saved = assignmentRepository.save(assignment);
    return assignmentMapper.toAssignmentResponse(saved);
  }

  @Override
  public AssignmentResponse createLibraryAssignment(CreateAssignmentRequest request) {
    String teacherId = AuthenticationUtil.getUserIdFromToken();
    Assignment assignment = assignmentMapper.toAssignment(request);
    assignment.setRoadmapId(null);
    assignment.setAllocationId(null);
    assignment.setRoadmapVersionId(null);
    assignment.setTeacherId(teacherId);
    assignment.setLibraryListed(true);
    assignment.setVisible(false);
    return assignmentMapper.toAssignmentResponse(assignmentRepository.save(assignment));
  }

  @Override
  public AssignmentResponse createClassAssignment(CreateAssignmentRequest request) {
    String teacherId = AuthenticationUtil.getUserIdFromToken();
    if (request == null || request.allocationId() == null || request.allocationId().isBlank())
      throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(request.allocationId(), teacherId);
    Assignment assignment = assignmentMapper.toAssignment(request);
    assignment.setRoadmapId(null);
    assignment.setAllocationId(allocation.getId());
    assignment.setRoadmapVersionId(allocation.getRoadmapVersionId());
    assignment.setTeacherId(teacherId);
    assignment.setLibraryListed(false);
    assignment.setVisible(false);
    return assignmentMapper.toAssignmentResponse(assignmentRepository.save(assignment));
  }

  @Override
  public AssignmentResponse updateAssignment(String id, UpdateAssignmentRequest request) {
    Assignment assignment = getOwnedAssignment(id);
    if (!assetMutationGuard.isMutable(RoadmapActivityAttachment.AssetType.ASSIGNMENT, id))
      throw new AppException(ErrorCode.LEARNING_ASSET_IMMUTABLE);

    if (request.title() != null && !request.title().isBlank()) {
      assignment.setTitle(request.title());
    }
    if (request.description() != null) {
      assignment.setDescription(request.description());
    }
    if (request.visible() != null) {
      assignment.setVisible(request.visible());
    }
    if (request.startDate() != null) {
      assignment.setStartDate(request.startDate());
    }
    if (request.endDate() != null) {
      assignment.setEndDate(request.endDate());
    }

    return assignmentMapper.toAssignmentResponse(assignmentRepository.save(assignment));
  }

  @Override
  public AssignmentResponse updateFileUrl(String id, UpdateAssignmentFileUrlRequest request) {
    Assignment assignment = getOwnedAssignment(id);
    if (!assetMutationGuard.isMutable(RoadmapActivityAttachment.AssetType.ASSIGNMENT, id))
      throw new AppException(ErrorCode.LEARNING_ASSET_IMMUTABLE);

    if (assignment.getType() != EAssignmentType.FILE_UPLOAD) {
      throw new AppException(ErrorCode.ASSIGNMENT_TYPE_MISMATCH);
    }

    assignment.setFileUrl(request.fileUrl());
    return assignmentMapper.toAssignmentResponse(assignmentRepository.save(assignment));
  }

  @Override
  public void deleteAssignment(String id) {
    Assignment assignment = getOwnedAssignment(id);
    if (!assetMutationGuard.isMutable(RoadmapActivityAttachment.AssetType.ASSIGNMENT, id))
      throw new AppException(ErrorCode.LEARNING_ASSET_IMMUTABLE);
    assignment.setIsDeleted(true);
    assignmentRepository.save(assignment);
  }

  @Override
  @Transactional(readOnly = true)
  public AssignmentResponse getAssignment(String id) {
    Assignment assignment = assignmentRepository.findByIdAndIsDeletedFalse(id)
        .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND));

    if (assignment.getRoadmapId() == null) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);

    RoadMap roadmap;
    if (assignment.getAllocationId() != null && AuthenticationUtil.hasRole("STUDENT")) {
      allocations.requireLearnerAllocationForRoadmap(assignment.getAllocationId(), assignment.getRoadmapId(), AuthenticationUtil.getUserIdFromToken());
      roadmap = roadMapRepository.findByIdAndIsDeletedFalse(assignment.getRoadmapId())
          .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));
    } else {
      roadmap = getAccessibleRoadmap(assignment.getRoadmapId());
    }
    if (AuthenticationUtil.hasRole("STUDENT") && !assignment.isVisible()) {
      throw new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND);
    }

    AssignmentResponse response = assignmentMapper.toAssignmentResponse(assignment);
    enrichAssignmentResponse(response, assignment, roadmap.getName());

    if (AuthenticationUtil.hasRole("STUDENT")) {
      String studentId = AuthenticationUtil.getUserIdFromToken();
      assignmentSubmissionRepository
          .findByAssignmentIdAndStudentIdAndIsDeletedFalse(id, studentId)
          .ifPresent(submission -> enrichStudentSubmissionState(response, submission));
    }

    return response;
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AssignmentResponse> getAssignmentsByRoadmap(String roadmapId, int page, int size,
      boolean visibleOnly) {
    getAccessibleRoadmap(roadmapId);

    Pageable pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "createdDate"));

    Page<Assignment> assignments = visibleOnly
        ? assignmentRepository.findByRoadmapIdAndVisibleTrueAndIsDeletedFalse(roadmapId, pageable)
        : assignmentRepository.findByRoadmapIdAndIsDeletedFalse(roadmapId, pageable);

    return toPageResponse(assignments, page, size, null, false);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AssignmentResponse> getMyAssignments(String roadmapId, int page, int size) {
    return getMyAssignments(roadmapId, page, size, null);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AssignmentResponse> getMyAssignments(String roadmapId, int page, int size, String allocationId) {
    String teacherId = AuthenticationUtil.getUserIdFromToken();
    Pageable pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "createdDate"));

    Page<Assignment> assignments;
    if (allocationId != null && !allocationId.isBlank()) {
      var allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
      if (roadmapId != null && !roadmapId.isBlank() && !Objects.equals(roadmapId, allocation.getRoadmapId()))
        throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
      if (allocation.getRoadmapVersionId() == null)
        return getCurrentPublishedAssignmentsForAllocation(allocation, roadmapVersionService.getCurrent(allocation.getRoadmapId()).name(), teacherId, page, size, pageable, true);
      return getTeacherAssignmentsWithLegacyAllocation(allocation, teacherId, page, size, pageable);
    } else {
      assignments = (roadmapId != null && !roadmapId.isBlank())
          ? assignmentRepository.findByTeacherIdAndRoadmapIdAndIsDeletedFalse(teacherId, roadmapId, pageable)
          : assignmentRepository.findByTeacherIdAndIsDeletedFalse(teacherId, pageable);
    }

    return toPageResponse(assignments, page, size, null, true);
  }

  private PageResponse<AssignmentResponse> getTeacherAssignmentsWithLegacyAllocation(
      ClassRoadmapAllocation allocation, String teacherId, int page, int size, Pageable pageable) {
    var legacy = assignmentRepository.findByTeacherIdAndAllocationIdAndIsDeletedFalse(
        teacherId, allocation.getId(), Pageable.unpaged(pageable.getSort())).getContent();
    List<AllocationActivity> items;
    String roadmapName;
    try {
      roadmapName = roadmapVersionService.getCurrent(allocation.getRoadmapId()).name();
      items = classAssignmentItems(allocation, teacherId);
    } catch (AppException error) {
      if (error.getErrorCode() != ErrorCode.ROADMAP_VERSION_NOT_FOUND) throw error;
      roadmapName = null;
      items = List.of();
    }
    int total = items.size() + legacy.size();
    int start = (int) Math.min(pageable.getOffset(), total);
    int end = Math.min(start + size, total);
    List<AssignmentResponse> responses = new java.util.ArrayList<>();
    for (int index = start; index < end; index++) {
      if (index < items.size()) {
        responses.add(toClassAssignment(items.get(index), allocation, roadmapName, teacherId, true));
      } else {
        Assignment asset = legacy.get(index - items.size());
        AssignmentResponse response = assignmentMapper.toAssignmentResponse(asset);
        enrichAssignmentResponse(response, asset, roadmapName);
        response.setAssignmentSource("LEGACY");
        responses.add(response);
      }
    }
    return workspacePage(responses, page, size, total);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AssignmentResponse> getStudentWorkspace(String roadmapId, int page, int size) {
    return getStudentWorkspace(roadmapId, page, size, null);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AssignmentResponse> getStudentWorkspace(String roadmapId, int page, int size, String allocationId) {
    return getStudentWorkspace(roadmapId, page, size, allocationId, null);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AssignmentResponse> getStudentWorkspace(String roadmapId, int page, int size, String allocationId,
      String roadmapVersionId) {
    String studentId = AuthenticationUtil.getUserIdFromToken();
    Pageable pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.ASC, "endDate"));

    if (allocationId != null && !allocationId.isBlank()) {
      ClassRoadmapAllocation allocation = allocations.requireLearnerAllocation(allocationId, studentId);
      if (roadmapId != null && !roadmapId.isBlank() && !Objects.equals(roadmapId, allocation.getRoadmapId())) {
        throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
      }
      RoadMap roadmap = roadMapRepository.findByIdAndIsDeletedFalse(allocation.getRoadmapId())
          .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));
      if (roadmapVersionId == null || roadmapVersionId.isBlank()) {
        return getCurrentPublishedAssignmentsForAllocation(allocation, roadmap.getName(), studentId, page, size, pageable);
      }
      String versionToRead = roadmapVersionId == null || roadmapVersionId.isBlank()
          ? allocation.getRoadmapVersionId() : roadmapVersionId;
      if (!Objects.equals(versionToRead, allocation.getRoadmapVersionId())) {
        allocations.requireHistoricalLearnerVersion(allocationId, allocation.getRoadmapId(), versionToRead, studentId);
      }
      List<Assignment> assignments = assignmentRepository.findByAllocationIdAndRoadmapVersionIdAndVisibleTrueAndIsDeletedFalse(
          allocationId, versionToRead, Sort.by(Sort.Direction.ASC, "endDate"));
      int start = Math.min((page - 1) * size, assignments.size());
      int end = Math.min(start + size, assignments.size());
      Page<Assignment> assignmentPage = new PageImpl<>(assignments.subList(start, end), pageable, assignments.size());
      return toPageResponse(assignmentPage, page, size, assignment -> {
        AssignmentResponse response = assignmentMapper.toAssignmentResponse(assignment);
        enrichAssignmentResponse(response, assignment, roadmap.getName());
        assignmentSubmissionRepository.findByAssignmentIdAndStudentIdAndIsDeletedFalse(assignment.getId(), studentId)
            .ifPresent(submission -> enrichStudentSubmissionState(response, submission));
        return response;
      }, false);
    }

    if (roadmapId == null || roadmapId.isBlank()) {
      return getAllClassAssignments(studentId, page, size, pageable);
    }

    List<RoadMap> accessibleRoadmaps = roadMapRepository.findByPermissions_UserIdAndIsDeletedFalse(studentId);
    if (roadmapId != null && !roadmapId.isBlank()) {
      accessibleRoadmaps = accessibleRoadmaps.stream()
          .filter(roadmap -> Objects.equals(roadmap.getId(), roadmapId))
          .toList();
    }

    if (accessibleRoadmaps.isEmpty()) {
      return PageResponse.<AssignmentResponse>builder()
          .currentPage(page)
          .pageSize(size)
          .totalPages(0)
          .totalElements(0)
          .data(List.of())
          .build();
    }

    List<String> roadmapIds = accessibleRoadmaps.stream().map(RoadMap::getId).toList();
    Map<String, String> roadmapNames = accessibleRoadmaps.stream().collect(Collectors.toMap(
        RoadMap::getId,
        RoadMap::getName,
        (existing, replacement) -> existing,
        LinkedHashMap::new));

    Map<String, String> publishedAssignmentRoadmaps = new LinkedHashMap<>();
    for (RoadMap roadmap : accessibleRoadmaps) {
      try {
        var published = roadmapVersionService.getCurrent(roadmap.getId());
        if (published.attachments() == null) continue;
        published.attachments().stream()
            .filter(item -> item.getAssetType() == RoadmapActivityAttachment.AssetType.ASSIGNMENT)
            .map(RoadmapActivityAttachment::getAssetId)
            .filter(Objects::nonNull)
            .forEach(assetId -> publishedAssignmentRoadmaps.putIfAbsent(assetId, roadmap.getId()));
      } catch (AppException unpublishedRoadmap) {
        // Accessible roadmaps may not have a Published snapshot yet.
      }
    }

    Map<String, Assignment> assignmentsById = assignmentRepository
        .findByRoadmapIdInAndVisibleTrueAndIsDeletedFalse(roadmapIds, Sort.by(Sort.Direction.ASC, "endDate"))
        .stream().collect(Collectors.toMap(Assignment::getId, Function.identity(), (existing, replacement) -> existing,
            LinkedHashMap::new));
    publishedAssignmentRoadmaps.forEach((assetId, attachedRoadmapId) ->
        assignmentRepository.findByIdAndIsDeletedFalse(assetId).ifPresent(assignment -> {
          if (!Objects.equals(assignment.getRoadmapId(), attachedRoadmapId)) assignment.setRoadmapId(attachedRoadmapId);
          assignmentsById.putIfAbsent(assetId, assignment);
        }));
    List<Assignment> assignments = assignmentsById.values().stream()
        .sorted(java.util.Comparator.comparing(Assignment::getEndDate,
            java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())))
        .toList();

    List<String> assignmentIds = assignments.stream().map(Assignment::getId).toList();
    Map<String, com.techmap.learning.entity.AssignmentSubmission> submissionsByAssignmentId = assignmentIds.isEmpty()
        ? Map.of()
        : assignmentSubmissionRepository.findByStudentIdAndAssignmentIdInAndIsDeletedFalse(studentId, assignmentIds)
            .stream()
            .collect(Collectors.toMap(
                com.techmap.learning.entity.AssignmentSubmission::getAssignmentId,
                Function.identity(),
                (existing, replacement) -> replacement,
                LinkedHashMap::new));

    int start = Math.min((page - 1) * size, assignments.size());
    int end = Math.min(start + size, assignments.size());
    Page<Assignment> assignmentPage = new PageImpl<>(assignments.subList(start, end), pageable, assignments.size());

    return toPageResponse(assignmentPage, page, size, assignment -> {
      AssignmentResponse response = assignmentMapper.toAssignmentResponse(assignment);
      enrichAssignmentResponse(response, assignment, roadmapNames.get(assignment.getRoadmapId()));
      enrichStudentSubmissionState(response, submissionsByAssignmentId.get(assignment.getId()));
      return response;
    }, false);
  }

  private PageResponse<AssignmentResponse> getCurrentPublishedAssignmentsForAllocation(ClassRoadmapAllocation allocation,
      String roadmapName, String studentId, int page, int size, Pageable pageable) {
    return getCurrentPublishedAssignmentsForAllocation(allocation, roadmapName, studentId, page, size, pageable, false);
  }

  private PageResponse<AssignmentResponse> getCurrentPublishedAssignmentsForAllocation(ClassRoadmapAllocation allocation,
      String roadmapName, String actorId, int page, int size, Pageable pageable, boolean teacher) {
    var items = classAssignmentItems(allocation, actorId);
    int start = (int) Math.min(pageable.getOffset(), items.size());
    int end = Math.min(start + size, items.size());
    var responses = items.subList(start, end).stream()
        .map(item -> toClassAssignment(item, allocation, roadmapName, actorId, teacher)).toList();
    return workspacePage(responses, page, size, items.size());
  }

  private PageResponse<AssignmentResponse> getAllClassAssignments(String studentId, int page, int size, Pageable pageable) {
    var now = java.time.Instant.now();
    var entries = allocations.listLearnerAllocations(studentId).stream()
        .filter(entry -> entry.allocation().getStartAt() == null || !now.isBefore(entry.allocation().getStartAt()))
        .toList();
    var roadmapNames = roadMapRepository.findAllById(entries.stream()
        .map(entry -> entry.allocation().getRoadmapId()).distinct().toList()).stream()
        .filter(roadmap -> !Boolean.TRUE.equals(roadmap.getIsDeleted()))
        .collect(Collectors.toMap(RoadMap::getId, RoadMap::getName));
    record ScopedItem(ClassRoadmapAllocationService.LearnerAllocation entry,
        AllocationActivity item) {}
    var items = entries.stream().flatMap(entry -> {
      var allocation = entry.allocation();
      if (!roadmapNames.containsKey(allocation.getRoadmapId())) return Stream.<ScopedItem>empty();
      try {
        return classAssignmentItems(allocation, studentId).stream().map(item -> new ScopedItem(entry, item));
      } catch (AppException e) {
        if (e.getErrorCode() == ErrorCode.ROADMAP_VERSION_NOT_FOUND) return Stream.<ScopedItem>empty();
        throw e;
      }
    }).sorted(Comparator.<ScopedItem, java.time.Instant>comparing(scoped -> scoped.item().effectiveDeadlineAt(),
        Comparator.nullsLast(Comparator.naturalOrder()))
        .thenComparing(scoped -> scoped.entry().allocation().getId())
        .thenComparing(scoped -> scoped.item().logicalActivityId())).toList();
    int start = (int) Math.min(pageable.getOffset(), items.size());
    int end = Math.min(start + size, items.size());
    var responses = items.subList(start, end).stream().map(scoped -> {
      var allocation = scoped.entry().allocation();
      var response = toClassAssignment(scoped.item(), allocation, roadmapNames.get(allocation.getRoadmapId()), studentId, false);
      response.setClassName(scoped.entry().className());
      return response;
    }).toList();
    return workspacePage(responses, page, size, items.size());
  }

  private List<AllocationActivity> classAssignmentItems(
      ClassRoadmapAllocation allocation, String actorId) {
    return allocations.learningItems(allocation.getClassId(), allocation.getId(), actorId).stream()
        .filter(item -> item.assetType() == RoadmapActivityAttachment.AssetType.ASSIGNMENT).toList();
  }

  private AssignmentResponse toClassAssignment(AllocationActivity item,
      ClassRoadmapAllocation allocation, String roadmapName, String actorId, boolean teacher) {
    Assignment assignment = assignmentRepository.findByIdAndIsDeletedFalse(item.assetId())
        .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND));
    AssignmentResponse response = assignmentMapper.toAssignmentResponse(assignment);
    response.setAllocationId(allocation.getId());
    response.setClassId(allocation.getClassId());
    response.setRoadmapId(allocation.getRoadmapId());
    response.setLogicalActivityId(item.logicalActivityId());
    response.setRoadmapVersionId(null);
    enrichAssignmentResponse(response, assignment, roadmapName);
    response.setEffectiveStartAt(item.effectiveStartAt());
    response.setEffectiveDeadlineAt(item.effectiveDeadlineAt());
    response.setStartDate(item.effectiveStartAt() == null ? null : Date.from(item.effectiveStartAt()));
    response.setEndDate(item.effectiveDeadlineAt() == null ? null : Date.from(item.effectiveDeadlineAt()));
    response.setCanGrade(teacher);
    if (teacher) response.setAssignmentSource(item.placementId() == null ? "PUBLISHED_ROADMAP" : "CLASS_PLACEMENT");
    response.setCanSubmit(!teacher);
    response.setCanEditSubmission(!teacher);
    var now = java.time.Instant.now();
    String scheduleStatus = item.effectiveStartAt() != null && now.isBefore(item.effectiveStartAt()) ? "UPCOMING"
        : item.effectiveDeadlineAt() != null && now.isAfter(item.effectiveDeadlineAt()) ? "OVERDUE" : "OPEN";
    response.setWorkspaceStatus(scheduleStatus);
    if (!teacher) {
      assignmentSubmissionRepository.findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc(assignment.getId(), actorId)
          .stream().filter(value -> !Boolean.TRUE.equals(value.getIsDeleted())
              && Objects.equals(allocation.getId(), value.getAllocationId())
              && Objects.equals(item.logicalActivityId(), value.getLogicalActivityId()))
          .findFirst().ifPresent(submission -> {
            enrichStudentSubmissionState(response, submission);
            boolean editable = "ACTIVE".equals(response.getWorkspaceStatus());
            if (editable) response.setWorkspaceStatus(scheduleStatus);
            response.setCanSubmit(editable);
            response.setCanEditSubmission(editable);
          });
    }
    return response;
  }

  private PageResponse<AssignmentResponse> workspacePage(List<AssignmentResponse> responses, int page, int size, int total) {
    return PageResponse.<AssignmentResponse>builder().data(responses).currentPage(page).pageSize(size)
        .totalElements((long) total).totalPages((total + size - 1) / size).build();
  }

  // --- helpers ---

  private Assignment getOwnedAssignment(String id) {
    Assignment assignment = assignmentRepository.findByIdAndIsDeletedFalse(id)
        .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND));

    String currentUserId = AuthenticationUtil.getUserIdFromToken();
    if (!Objects.equals(assignment.getTeacherId(), currentUserId)) {
      throw new AppException(ErrorCode.FORBIDDEN);
    }
    return assignment;
  }

  private RoadMap getAccessibleRoadmap(String roadmapId) {
    RoadMap roadmap = roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)
        .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));

    String userId = AuthenticationUtil.getUserIdFromToken();
    if (Objects.equals(roadmap.getOwnerId(), userId)) {
      return roadmap;
    }

    boolean hasViewAccess = roadmap.getPermissions() != null && roadmap.getPermissions().stream()
        .filter(p -> Objects.equals(p.getUserId(), userId))
        .map(RoadMapAccessPermission::getPermission)
        .anyMatch(p -> p == ERoadMapPermission.VIEW
            || p == ERoadMapPermission.EDIT
            || p == ERoadMapPermission.OWNER);

    if (!hasViewAccess) {
      throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
    }
    return roadmap;
  }

  private RoadMap getEditableRoadmap(String roadmapId) {
    RoadMap roadmap = getAccessibleRoadmap(roadmapId);

    String userId = AuthenticationUtil.getUserIdFromToken();

    if (Objects.equals(roadmap.getOwnerId(), userId)) {
      return roadmap;
    }

    boolean hasEditAccess = roadmap.getPermissions() != null && roadmap.getPermissions().stream()
        .filter(p -> Objects.equals(p.getUserId(), userId))
        .map(RoadMapAccessPermission::getPermission)
        .anyMatch(p -> p == ERoadMapPermission.EDIT || p == ERoadMapPermission.OWNER);

    if (!hasEditAccess) {
      throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
    }
    return roadmap;
  }

  private void enrichAssignmentResponse(AssignmentResponse response, Assignment assignment, String roadmapName) {
    Date now = new Date();
    boolean hasStarted = assignment.getStartDate() == null || !assignment.getStartDate().after(now);
    boolean isClosed = assignment.getEndDate() != null && assignment.getEndDate().before(now);

    response.setRoadmapName(roadmapName);
    response.setCanSubmit(hasStarted && !isClosed && assignment.isVisible());
    response.setCanEditSubmission(hasStarted && !isClosed && assignment.isVisible());
    response.setCanGrade(isClosed);
    response.setWorkspaceStatus(resolveWorkspaceStatus(assignment, null));
  }

  private void enrichStudentSubmissionState(AssignmentResponse response,
      com.techmap.learning.entity.AssignmentSubmission submission) {
    if (submission == null) {
      return;
    }

    response.setSubmissionId(submission.getId());
    response.setSubmissionStatus(submission.getStatus() != null ? submission.getStatus().name() : null);
    response.setSubmittedAt(submission.getSubmittedAt());
    response.setFeedback(submission.getFeedback());
    response.setGrade(null);
    response.setGradeVisible(false);
    response.setWorkspaceStatus(resolveWorkspaceStatus(null, submission));
  }

  private String resolveWorkspaceStatus(Assignment assignment,
      com.techmap.learning.entity.AssignmentSubmission submission) {
    Date now = new Date();
    Date startDate = assignment != null ? assignment.getStartDate() : null;
    Date endDate = assignment != null ? assignment.getEndDate() : null;

    if (assignment != null && startDate != null && startDate.after(now)) {
      return "UPCOMING";
    }

    if (submission != null && (submission.getStatus() == com.techmap.learning.enums.ESubmissionStatus.GRADED
        || submission.getFeedback() != null && !submission.getFeedback().isBlank())) {
      return "REVIEWED";
    }

    if (submission != null && submission.getSubmittedAt() != null) {
      return "SUBMITTED";
    }

    if (assignment != null && endDate != null && endDate.before(now)) {
      return "CLOSED";
    }

    return "ACTIVE";
  }

  private PageResponse<AssignmentResponse> toPageResponse(Page<Assignment> page, int currentPage, int size,
      Function<Assignment, AssignmentResponse> mapperOverride, boolean includeRoadmapName) {
    Map<String, String> roadmapNames = includeRoadmapName
        ? roadMapRepository.findAllById(page.getContent().stream().map(Assignment::getRoadmapId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(
                RoadMap::getId,
                RoadMap::getName,
                (existing, replacement) -> existing,
                LinkedHashMap::new))
        : Map.of();

    return PageResponse.<AssignmentResponse>builder()
        .data(page.getContent().stream().map(assignment -> {
          if (mapperOverride != null) {
            return mapperOverride.apply(assignment);
          }

          AssignmentResponse response = assignmentMapper.toAssignmentResponse(assignment);
          enrichAssignmentResponse(response, assignment, roadmapNames.get(assignment.getRoadmapId()));
          return response;
        }).toList())
        .currentPage(currentPage)
        .pageSize(size)
        .totalPages(page.getTotalPages())
        .totalElements(page.getTotalElements())
        .build();
  }
}
