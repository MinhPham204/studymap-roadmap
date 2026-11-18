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

  @org.springframework.data.mongodb.repository.Query("{'assignment_id':?0,'student_id':?1,'allocation_id':null,'is_deleted':false}")
  Optional<AssignmentSubmission> findByAssignmentIdAndStudentIdAndIsDeletedFalse(String assignmentId, String studentId);

  @org.springframework.data.mongodb.repository.Query("{'assignment_id':?0,'allocation_id':null,'is_deleted':false}")
  Page<AssignmentSubmission> findByAssignmentIdAndIsDeletedFalse(String assignmentId, Pageable pageable);

  @org.springframework.data.mongodb.repository.Query("{'student_id':?0,'assignment_id':{$in:?1},'allocation_id':null,'is_deleted':false}")
  List<AssignmentSubmission> findByStudentIdAndAssignmentIdInAndIsDeletedFalse(String studentId, List<String> assignmentIds);
}
