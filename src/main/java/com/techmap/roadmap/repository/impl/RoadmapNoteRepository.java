package com.techmap.roadmap.repository.impl;

import com.techmap.roadmap.entity.RoadmapNote;
import com.techmap.roadmap.repository.BaseRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RoadmapNoteRepository extends BaseRepository<RoadmapNote, String> {
  Page<RoadmapNote> findAllByUserIdAndIsDeletedFalse(String userId, Pageable pageable);

  /**
   * Find a user's note on a specific roadmap (regardless of deletion status)
   */
  Optional<RoadmapNote> findByRoadmapIdAndUserId(String roadmapId, String userId);

  /**
   * Find a user's active (non-deleted) note on a specific roadmap
   */
  Optional<RoadmapNote> findByRoadmapIdAndUserIdAndIsDeletedFalse(String roadmapId, String userId);

  /**
   * List all active notes on a roadmap with pagination
   */
  Page<RoadmapNote> findAllByRoadmapIdAndIsDeletedFalse(String roadmapId, Pageable pageable);

  /**
   * Check if a note exists for a user on a roadmap
   */
  boolean existsByRoadmapIdAndUserIdAndIsDeletedFalse(String roadmapId, String userId);
}
