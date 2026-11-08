package com.techmap.roadmap.repository.impl;

import com.techmap.roadmap.entity.RoadmapCategoryGroup;
import com.techmap.roadmap.repository.BaseRepository;

import java.util.List;
import java.util.Optional;

public interface RoadmapCategoryGroupRepository extends BaseRepository<RoadmapCategoryGroup, String> {
    Optional<RoadmapCategoryGroup> findByIdAndIsDeletedFalse(String id);
    Optional<RoadmapCategoryGroup> findByNameIgnoreCaseAndIsDeletedFalse(String name);
    Optional<RoadmapCategoryGroup> findByNameIgnoreCase(String name);
    List<RoadmapCategoryGroup> findAllByIsDeletedFalseOrderByNameAsc();
}
