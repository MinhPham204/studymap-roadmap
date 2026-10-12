package com.techmap.learning.service.impl;

import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.dto.request.assignment.UpdateAssignmentFileUrlRequest;
import com.techmap.learning.dto.request.assignment.UpdateAssignmentRequest;
import com.techmap.learning.dto.response.assignment.AssignmentResponse;
import com.techmap.learning.entity.Assignment;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.learning.mapper.AssignmentMapper;
import com.techmap.learning.repository.impl.AssignmentRepository;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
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
public class AssignmentServiceImpl implements IAssignmentService {

  AssignmentRepository assignmentRepository;
  RoadMapRepository roadMapRepository;
  com.techmap.learning.repository.impl.AssignmentSubmissionRepository assignmentSubmissionRepository;
  AssignmentMapper assignmentMapper;

  @Override
  public AssignmentResponse createAssignment(String roadmapId, CreateAssignmentRequest request) {
    RoadMap roadmap = getEditableRoadmap(roadmapId);

    String teacherId = AuthenticationUtil.getUserIdFromToken();

    Assignment assignment = assignmentMapper.toAssignment(request);
    assignment.setRoadmapId(roadmap.getId());
    assignment.setTeacherId(teacherId);

    Assignment saved = assignmentRepository.save(assignment);
    return assignmentMapper.toAssignmentResponse(saved);
  }

  @Override
  public AssignmentResponse updateAssignment(String id, UpdateAssignmentRequest request) {
    Assignment assignment = getOwnedAssignment(id);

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

    if (assignment.getType() != EAssignmentType.FILE_UPLOAD) {
      throw new AppException(ErrorCode.ASSIGNMENT_TYPE_MISMATCH);
    }

    assignment.setFileUrl(request.fileUrl());
    return assignmentMapper.toAssignmentResponse(assignmentRepository.save(assignment));
  }

  @Override
  public void deleteAssignment(String id) {
    Assignment assignment = getOwnedAssignment(id);
    assignment.setIsDeleted(true);
    assignmentRepository.save(assignment);
  }

  @Override
  @Transactional(readOnly = true)
  public AssignmentResponse getAssignment(String id) {
    Assignment assignment = assignmentRepository.findByIdAndIsDeletedFalse(id)
        .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND));

    RoadMap roadmap = getAccessibleRoadmap(assignment.getRoadmapId());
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
    String teacherId = AuthenticationUtil.getUserIdFromToken();
    Pageable pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "createdDate"));

    Page<Assignment> assignments = (roadmapId != null && !roadmapId.isBlank())
        ? assignmentRepository.findByTeacherIdAndRoadmapIdAndIsDeletedFalse(teacherId, roadmapId, pageable)
        : assignmentRepository.findByTeacherIdAndIsDeletedFalse(teacherId, pageable);

    return toPageResponse(assignments, page, size, null, true);
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AssignmentResponse> getStudentWorkspace(String roadmapId, int page, int size) {
    String studentId = AuthenticationUtil.getUserIdFromToken();
    Pageable pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.ASC, "endDate"));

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

    List<Assignment> assignments = assignmentRepository
        .findByRoadmapIdInAndVisibleTrueAndIsDeletedFalse(roadmapIds, Sort.by(Sort.Direction.ASC, "endDate"));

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

    if (submission != null && submission.getFeedback() != null && !submission.getFeedback().isBlank()) {
      return "REVIEWED";
    }

    if (submission != null) {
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
