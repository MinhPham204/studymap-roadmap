package com.techmap.learning.repository;

import com.techmap.learning.entity.Quiz;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface QuizRepository extends MongoRepository<Quiz, String> {

        List<Quiz> findByTeacherIdAndDeletedFalse(String teacherId);

        List<Quiz> findByRoadmapIdInAndDeletedFalse(List<String> roadmapIds);

        List<Quiz> findByRoadmapIdInAndDeletedFalseAndVisibleTrue(List<String> roadmapIds);

        List<Quiz> findByRoadmapIdAndDeletedFalse(String roadmapId);

        boolean existsByIdAndTeacherIdAndDeletedFalse(String id, String teacherId);

        long countByTeacherIdAndDeletedFalse(String teacherId);

        Page<Quiz> findByTeacherIdAndDeletedFalse(String teacherId, Pageable pageable);

        Page<Quiz> findByTeacherIdAndDeletedFalseAndRoadmapId(String teacherId, String roadmapId, Pageable pageable);

        Page<Quiz> findByTeacherIdAndDeletedFalseAndVisible(String teacherId, Boolean visible, Pageable pageable);

        Page<Quiz> findByTeacherIdAndDeletedFalseAndRoadmapIdAndVisible(
                        String teacherId,
                        String roadmapId,
                        Boolean visible,
                        Pageable pageable);

        Page<Quiz> findByTeacherIdAndDeletedFalseAndTitleContainingIgnoreCase(
                        String teacherId,
                        String title,
                        Pageable pageable);

        Page<Quiz> findByTeacherIdAndDeletedFalseAndRoadmapIdAndTitleContainingIgnoreCase(
                        String teacherId,
                        String roadmapId,
                        String title,
                        Pageable pageable);

        Page<Quiz> findByTeacherIdAndDeletedFalseAndVisibleAndTitleContainingIgnoreCase(
                        String teacherId,
                        Boolean visible,
                        String title,
                        Pageable pageable);

        Page<Quiz> findByTeacherIdAndDeletedFalseAndRoadmapIdAndVisibleAndTitleContainingIgnoreCase(
                        String teacherId,
                        String roadmapId,
                        Boolean visible,
                        String title,
                        Pageable pageable);

        List<Quiz> findByNodeIdAndVisibleTrueAndDeletedFalse(String nodeId);

        List<Quiz> findByNodeIdInAndDeletedFalse(List<String> nodeIds);

        List<Quiz> findByNodeIdInAndDeletedFalseAndVisibleTrue(List<String> nodeIds);

        Page<Quiz> findByTeacherIdAndDeletedFalseAndNodeId(String teacherId, String nodeId, Pageable pageable);

        Page<Quiz> findByTeacherIdAndDeletedFalseAndNodeIdAndVisible(
                        String teacherId,
                        String nodeId,
                        Boolean visible,
                        Pageable pageable);

        // Roadmap-scoped queries (all teachers, no teacherId filter)
        Page<Quiz> findByRoadmapIdAndDeletedFalse(String roadmapId, Pageable pageable);

        Page<Quiz> findByRoadmapIdAndDeletedFalseAndVisible(String roadmapId, Boolean visible, Pageable pageable);

        Page<Quiz> findByRoadmapIdAndDeletedFalseAndTitleContainingIgnoreCase(
                        String roadmapId,
                        String title,
                        Pageable pageable);

        Page<Quiz> findByRoadmapIdAndDeletedFalseAndVisibleAndTitleContainingIgnoreCase(
                        String roadmapId,
                        Boolean visible,
                        String title,
                        Pageable pageable);

        @Query(value = "{ 'roadmap_id': { $in: ?0 }, 'deleted': false, 'visible': true,"
                        + " '$or': [ { 'end_date': null }, { 'end_date': { '$gte': ?1 } } ]"
                        + " }")
        Page<Quiz> findAvailableByRoadmapIds(List<String> roadmapIds, LocalDateTime now, Pageable pageable);

        default List<Quiz> findByTeacherId(String teacherId) {
                return findByTeacherIdAndDeletedFalse(teacherId);
        }

        default boolean existsByIdAndTeacherId(String id, String teacherId) {
                return existsByIdAndTeacherIdAndDeletedFalse(id, teacherId);
        }

        default Optional<Quiz> findByIdAndNotDeleted(String id) {
                return findById(id).filter(quiz -> !Boolean.TRUE.equals(quiz.getDeleted()));
        }

        default long countByTeacherIdAndNotDeleted(String teacherId) {
                return countByTeacherIdAndDeletedFalse(teacherId);
        }
}
