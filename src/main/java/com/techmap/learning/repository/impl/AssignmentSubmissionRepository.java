package com.techmap.learning.repository.impl;

import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.roadmap.repository.BaseRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AssignmentSubmissionRepository extends BaseRepository<AssignmentSubmission, String> {

  List<AssignmentSubmission> findByAssignmentIdAndStudentIdOrderBySubmissionRoundDescSubmittedAtDesc(String assignmentId, String studentId);

  Optional<AssignmentSubmission> findByAssignmentIdAndStudentIdAndIsDeletedFalse(String assignmentId, String studentId);

  Page<AssignmentSubmission> findByAssignmentIdAndIsDeletedFalse(String assignmentId, Pageable pageable);

  List<AssignmentSubmission> findByStudentIdAndAssignmentIdInAndIsDeletedFalse(String studentId, List<String> assignmentIds);
}
