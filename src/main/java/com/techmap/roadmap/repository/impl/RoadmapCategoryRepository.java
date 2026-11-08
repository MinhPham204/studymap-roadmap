package com.techmap.roadmap.repository.impl;

import com.techmap.roadmap.entity.RoadmapCategory;
import com.techmap.roadmap.repository.BaseRepository;

import java.util.List;
import java.util.Optional;

public interface RoadmapCategoryRepository extends BaseRepository<RoadmapCategory, String> {
    Optional<RoadmapCategory> findByIdAndIsDeletedFalse(String roadmapCategoryId);

    List<RoadmapCategory> findAllByIsDeletedFalseAndNameContainingIgnoreCase(String categoryName);

    List<RoadmapCategory> findAllByIsDeletedFalseAndGroupId(String groupId);

    long countByIsDeletedFalseAndGroupId(String groupId);

    List<RoadmapCategory> findAllByIsDeletedFalseAndGroupIdIsNull();

    long countByIsDeletedFalseAndGroupIdIsNull();
}
