package com.techmap.learning.repository;

import com.techmap.learning.entity.FlashcardStudySession;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface FlashcardStudySessionRepository extends MongoRepository<FlashcardStudySession, String> {
  Optional<FlashcardStudySession> findFirstBySetIdAndStudentIdAndStatusOrderByCreatedAtDesc(
      String setId, String studentId, FlashcardStudySession.Status status);
  Optional<FlashcardStudySession> findFirstBySetIdAndStudentIdAndAllocationIdIsNullAndStatusOrderByCreatedAtDesc(
      String setId, String studentId, FlashcardStudySession.Status status);
  Optional<FlashcardStudySession> findByIdAndStudentId(String id, String studentId);
  List<FlashcardStudySession> findBySetId(String setId);
  List<FlashcardStudySession> findBySetIdAndStudentId(String setId, String studentId);
}
