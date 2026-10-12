package com.techmap.learning.repository;

import com.techmap.learning.entity.FlashcardSet;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface FlashcardSetRepository extends MongoRepository<FlashcardSet, String> {
  Optional<FlashcardSet> findByIdAndDeletedFalse(String id);
  List<FlashcardSet> findByTeacherIdAndDeletedFalseOrderByCreatedAtDesc(String teacherId);
  List<FlashcardSet> findByTeacherIdAndRoadmapIdAndDeletedFalseOrderByCreatedAtDesc(String teacherId, String roadmapId);
  List<FlashcardSet> findByRoadmapIdInAndVisibleTrueAndDeletedFalseOrderByCreatedAtDesc(List<String> roadmapIds);
}
