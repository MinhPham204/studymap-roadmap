package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.request.roadmapnote.CreateRoadmapNoteRequest;
import com.techmap.roadmap.dto.request.roadmapnote.UpdateRoadmapNoteRequest;
import com.techmap.roadmap.dto.response.roadmapnote.RoadmapNoteResponse;

/**
 * Service for managing roadmap notes.
 * Notes are personal, user-scoped annotations on roadmaps.
 */
public interface IRoadmapNoteService {

  /**
   * Create a new note for the current user on a roadmap.
   * 
   * @param roadmapId the roadmap ID
   * @param request   the note creation request
   * @return the created note response
   * @throws AccessDeniedException   if the user cannot access the roadmap
   * @throws RecordNotFoundException if the roadmap does not exist
   */
  RoadmapNoteResponse createNote(String roadmapId, CreateRoadmapNoteRequest request);

  /**
   * Get the current user's note on a roadmap.
   * 
   * @param roadmapId the roadmap ID
   * @return the note response
   * @throws AccessDeniedException   if the user cannot access the roadmap
   * @throws RecordNotFoundException if the note or roadmap does not exist
   */
  RoadmapNoteResponse getNoteByRoadmapAndUser(String roadmapId);

  /**
   * Update the current user's note on a roadmap.
   * 
   * @param roadmapId the roadmap ID
   * @param noteId    the note ID
   * @param request   the update request
   * @return the updated note response
   * @throws AccessDeniedException   if the user does not own the note
   * @throws RecordNotFoundException if the note or roadmap does not exist
   */
  RoadmapNoteResponse updateNote(String roadmapId, String noteId, UpdateRoadmapNoteRequest request);

  /**
   * Delete (soft-delete) the current user's note on a roadmap.
   * 
   * @param roadmapId the roadmap ID
   * @param noteId    the note ID
   * @throws AccessDeniedException   if the user does not own the note
   * @throws RecordNotFoundException if the note or roadmap does not exist
   */
  void deleteNote(String roadmapId, String noteId);
}
