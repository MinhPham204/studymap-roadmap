package com.techmap.roadmap.repository.impl;

import com.techmap.roadmap.entity.RoadmapFocusTracking;
import com.techmap.roadmap.repository.BaseRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RoadmapFocusTrackingRepository extends BaseRepository<RoadmapFocusTracking, String> {
  Page<RoadmapFocusTracking> findAllByUserIdAndIsDeletedFalse(String userId, Pageable pageable);

  List<RoadmapFocusTracking> findAllByUserIdAndIsDeletedFalse(String userId);

  Optional<RoadmapFocusTracking> findByIdAndUserIdAndIsDeletedFalse(String id, String userId);
}
