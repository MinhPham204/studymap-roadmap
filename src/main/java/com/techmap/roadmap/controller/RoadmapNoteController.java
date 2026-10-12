package com.techmap.roadmap.controller;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.roadmap.config.aop.annotation.CheckRoadmapAccess;
import com.techmap.roadmap.config.aop.annotation.RequireEditAccess;
import com.techmap.roadmap.dto.request.roadmapnote.CreateRoadmapNoteRequest;
import com.techmap.roadmap.dto.request.roadmapnote.UpdateRoadmapNoteRequest;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.dto.response.roadmapnote.RoadmapNoteResponse;
import com.techmap.roadmap.service.IRoadmapNoteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;

@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("api/roadmap")
@Tag(name = "Roadmap note controller")
public class RoadmapNoteController {

  IRoadmapNoteService roadmapNoteService;

  @Operation(summary = "Create or update roadmap note", description = "Create a new note or update existing note for the current user on a roadmap")
  @PostMapping("/{roadmapId}/notes")
  @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<RoadmapNoteResponse> createNote(
      @PathVariable String roadmapId,
      @Valid @RequestBody CreateRoadmapNoteRequest request) {
    return ApiResponse.<RoadmapNoteResponse>builder()
        .result(roadmapNoteService.createNote(roadmapId, request))
        .message("Note created successfully")
        .build();
  }

  @Operation(summary = "Get user's note on roadmap", description = "Retrieve the current user's note on a specific roadmap")
  @GetMapping("/{roadmapId}/notes")
  @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
  public ApiResponse<RoadmapNoteResponse> getMyNote(
      @PathVariable String roadmapId) {
    return ApiResponse.<RoadmapNoteResponse>builder()
        .result(roadmapNoteService.getNoteByRoadmapAndUser(roadmapId))
        .build();
  }

  @Operation(summary = "List all notes on roadmap", description = "Get all notes on a roadmap (owner/editor only)")
  @GetMapping("/{roadmapId}/notes/all")
  @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
  public ApiResponse<PageResponse<RoadmapNoteResponse>> getAllNotes(
      @PathVariable String roadmapId,
      @RequestParam(value = "page", required = false, defaultValue = "1") int page,
      @RequestParam(value = "size", required = false, defaultValue = "10") int size) {
    return ApiResponse.<PageResponse<RoadmapNoteResponse>>builder()
        .result(roadmapNoteService.getAllNotesOnRoadmap(roadmapId, page, size))
        .build();
  }

  @Operation(summary = "Update roadmap note", description = "Update the current user's note on a roadmap")
  @PatchMapping("/{roadmapId}/notes/{noteId}")
  @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
  public ApiResponse<RoadmapNoteResponse> updateNote(
      @PathVariable String roadmapId,
      @PathVariable String noteId,
      @Valid @RequestBody UpdateRoadmapNoteRequest request) {
    return ApiResponse.<RoadmapNoteResponse>builder()
        .result(roadmapNoteService.updateNote(roadmapId, noteId, request))
        .message("Note updated successfully")
        .build();
  }

  @Operation(summary = "Delete roadmap note", description = "Delete (soft-delete) the current user's note on a roadmap")
  @DeleteMapping("/{roadmapId}/notes/{noteId}")
  @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteNote(
      @PathVariable String roadmapId,
      @PathVariable String noteId) {
    roadmapNoteService.deleteNote(roadmapId, noteId);
  }
}
