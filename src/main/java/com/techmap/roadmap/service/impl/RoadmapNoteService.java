package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.request.roadmapnote.CreateRoadmapNoteRequest;
import com.techmap.roadmap.dto.request.roadmapnote.UpdateRoadmapNoteRequest;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.dto.response.roadmapnote.RoadmapNoteResponse;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.entity.RoadmapNote;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.mapper.RoadmapNoteMapper;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.repository.impl.RoadmapNoteRepository;
import com.techmap.roadmap.service.IRoadmapNoteService;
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

import java.util.Objects;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional
public class RoadmapNoteService implements IRoadmapNoteService {

  RoadmapNoteRepository roadmapNoteRepository;
  RoadMapRepository roadMapRepository;
  RoadmapNoteMapper roadmapNoteMapper;

  @Override
  public RoadmapNoteResponse createNote(String roadmapId, CreateRoadmapNoteRequest request) {
    // Verify user has access to the roadmap
    RoadMap roadmap = getAccessibleRoadmap(roadmapId);

    String userId = AuthenticationUtil.getUserIdFromToken();

    // Create new note or update existing one (upsert behavior)
    RoadmapNote note = roadmapNoteRepository
        .findByRoadmapIdAndUserId(roadmapId, userId)
        .orElseGet(() -> {
          RoadmapNote newNote = new RoadmapNote();
          newNote.setRoadmapId(roadmapId);
          newNote.setUserId(userId);
          return newNote;
        });

    note.setContent(request.content().trim());
    note.setIsDeleted(false);

    RoadmapNote savedNote = roadmapNoteRepository.save(note);
    return roadmapNoteMapper.toRoadmapNoteResponse(savedNote);
  }

  @Override
  public RoadmapNoteResponse getNoteByRoadmapAndUser(String roadmapId) {
    // Verify user has access to the roadmap
    getAccessibleRoadmap(roadmapId);

    String userId = AuthenticationUtil.getUserIdFromToken();

    RoadmapNote note = roadmapNoteRepository
        .findByRoadmapIdAndUserIdAndIsDeletedFalse(roadmapId, userId)
        .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));

    return roadmapNoteMapper.toRoadmapNoteResponse(note);
  }

  @Override
  public PageResponse<RoadmapNoteResponse> getAllNotesOnRoadmap(String roadmapId, int page, int size) {
    // Verify user has access to the roadmap
    RoadMap roadmap = getAccessibleRoadmap(roadmapId);

    String userId = AuthenticationUtil.getUserIdFromToken();

    // Only owner or editors can view all notes
    if (!isOwnerOrEditor(roadmap, userId)) {
      throw new AppException(ErrorCode.FORBIDDEN);
    }

    Pageable pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "createdDate"));
    Page<RoadmapNote> notesPage = roadmapNoteRepository.findAllByRoadmapIdAndIsDeletedFalse(roadmapId, pageable);

    return PageResponse.<RoadmapNoteResponse>builder()
        .data(notesPage.getContent().stream()
            .map(roadmapNoteMapper::toRoadmapNoteResponse)
            .toList())
        .currentPage(page)
        .pageSize(size)
        .totalPages(notesPage.getTotalPages())
        .totalElements(notesPage.getTotalElements())
        .build();
  }

  @Override
  public RoadmapNoteResponse updateNote(String roadmapId, String noteId, UpdateRoadmapNoteRequest request) {
    // Verify roadmap exists and is accessible
    getAccessibleRoadmap(roadmapId);

    String userId = AuthenticationUtil.getUserIdFromToken();

    // Get the note and verify ownership
    RoadmapNote note = roadmapNoteRepository.findById(noteId)
        .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));

    // Verify note belongs to the specified roadmap
    if (!Objects.equals(note.getRoadmapId(), roadmapId)) {
      throw new AppException(ErrorCode.RESOURCE_NOT_FOUND);
    }

    // Verify note belongs to the current user
    if (!Objects.equals(note.getUserId(), userId)) {
      throw new AppException(ErrorCode.FORBIDDEN);
    }

    // Update only the content field
    roadmapNoteMapper.updateRoadmapNoteFromRequest(request, note);

    RoadmapNote updatedNote = roadmapNoteRepository.save(note);
    return roadmapNoteMapper.toRoadmapNoteResponse(updatedNote);
  }

  @Override
  public void deleteNote(String roadmapId, String noteId) {
    // Verify roadmap exists and is accessible
    getAccessibleRoadmap(roadmapId);

    String userId = AuthenticationUtil.getUserIdFromToken();

    // Get the note and verify ownership
    RoadmapNote note = roadmapNoteRepository.findById(noteId)
        .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));

    // Verify note belongs to the specified roadmap
    if (!Objects.equals(note.getRoadmapId(), roadmapId)) {
      throw new AppException(ErrorCode.RESOURCE_NOT_FOUND);
    }

    // Verify note belongs to the current user
    if (!Objects.equals(note.getUserId(), userId)) {
      throw new AppException(ErrorCode.FORBIDDEN);
    }

    // Soft delete
    roadmapNoteRepository.softDelete(note);
  }

  /**
   * Helper: Get accessible roadmap (same pattern as RoadmapInteractionService)
   */
  private RoadMap getAccessibleRoadmap(String roadmapId) {
    RoadMap roadMap = roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)
        .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));

    String userId = AuthenticationUtil.getUserIdFromToken();

    // Owner always has access
    if (Objects.equals(roadMap.getOwnerId(), userId)) {
      return roadMap;
    }

    // Check if user has permission
    boolean hasAccess = roadMap.getPermissions() != null && roadMap.getPermissions().stream()
        .filter(permission -> Objects.equals(permission.getUserId(), userId))
        .map(RoadMapAccessPermission::getPermission)
        .anyMatch(permission -> permission == ERoadMapPermission.VIEW
            || permission == ERoadMapPermission.EDIT
            || permission == ERoadMapPermission.OWNER);

    if (!hasAccess) {
      throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
    }

    return roadMap;
  }

  /**
   * Helper: Check if user is owner or has edit permission
   */
  private boolean isOwnerOrEditor(RoadMap roadmap, String userId) {
    // Check if owner
    if (Objects.equals(roadmap.getOwnerId(), userId)) {
      return true;
    }

    // Check if has EDIT permission
    return roadmap.getPermissions() != null && roadmap.getPermissions().stream()
        .filter(permission -> Objects.equals(permission.getUserId(), userId))
        .map(RoadMapAccessPermission::getPermission)
        .anyMatch(permission -> permission == ERoadMapPermission.EDIT || permission == ERoadMapPermission.OWNER);
  }
}
