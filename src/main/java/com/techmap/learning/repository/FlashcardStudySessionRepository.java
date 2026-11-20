package com.techmap.learning.repository;

import com.techmap.learning.entity.FlashcardStudySession;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.List;
import java.util.Optional;

public interface FlashcardStudySessionRepository extends MongoRepository<FlashcardStudySession, String> {
  default Optional<FlashcardStudySession> findFirstBySetIdAndStudentIdAndStatusOrderByCreatedAtDesc(
      String setId, String studentId, FlashcardStudySession.Status status) {
    return findFirstBySetIdAndStudentIdAndAllocationIdIsNullAndStatusOrderByCreatedAtDesc(setId, studentId, status);
  }
  Optional<FlashcardStudySession> findFirstBySetIdAndStudentIdAndAllocationIdIsNullAndStatusOrderByCreatedAtDesc(
      String setId, String studentId, FlashcardStudySession.Status status);

  Optional<FlashcardStudySession> findByIdAndStudentId(String id, String studentId);
  List<FlashcardStudySession> findBySetId(String setId);
  @Query("{ 'set_id': ?0, 'student_id': ?1, 'allocation_id': null }")
  List<FlashcardStudySession> findBySetIdAndStudentId(String setId, String studentId);
  Optional<FlashcardStudySession> findFirstBySetIdAndStudentIdAndAllocationIdAndStatusOrderByCreatedAtDesc(
      String setId, String studentId, String allocationId, FlashcardStudySession.Status status);
  List<FlashcardStudySession> findBySetIdAndStudentIdAndAllocationId(String setId, String studentId, String allocationId);
}
