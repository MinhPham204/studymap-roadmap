package com.techmap.learning.repository.impl;

import com.techmap.learning.entity.Assignment;
import com.techmap.roadmap.repository.BaseRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AssignmentRepository extends BaseRepository<Assignment, String> {

  Page<Assignment> findByRoadmapIdAndIsDeletedFalse(String roadmapId, Pageable pageable);

  Page<Assignment> findByRoadmapIdAndVisibleTrueAndIsDeletedFalse(String roadmapId, Pageable pageable);

  @Query("{'teacher_id': ?0, 'is_deleted': false, 'class_only': {$ne: true}}")
  Page<Assignment> findByTeacherIdAndIsDeletedFalse(String teacherId, Pageable pageable);

  Page<Assignment> findByTeacherIdAndRoadmapIdAndIsDeletedFalse(String teacherId, String roadmapId, Pageable pageable);

  Page<Assignment> findByTeacherIdAndAllocationIdAndIsDeletedFalse(String teacherId, String allocationId, Pageable pageable);

  Optional<Assignment> findByIdAndIsDeletedFalse(String id);

  List<Assignment> findByRoadmapIdInAndVisibleTrueAndIsDeletedFalse(List<String> roadmapIds, Sort sort);

  List<Assignment> findByAllocationIdAndVisibleTrueAndIsDeletedFalse(String allocationId, Sort sort);

  List<Assignment> findByAllocationIdAndRoadmapVersionIdAndVisibleTrueAndIsDeletedFalse(String allocationId, String roadmapVersionId, Sort sort);
}
