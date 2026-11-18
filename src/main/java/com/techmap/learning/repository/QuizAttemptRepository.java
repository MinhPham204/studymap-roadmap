package com.techmap.learning.repository;

import com.techmap.learning.entity.QuizAttempt;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface QuizAttemptRepository extends MongoRepository<QuizAttempt, String> {

    @Query(value = "{ 'quiz_id': ?0, 'student_id': ?1, 'deleted': false, 'allocation_id': null }", sort = "{ 'attempt_number': -1 }")
    List<QuizAttempt> findByQuizIdAndStudentId(String quizId, String studentId);

    @Query(value = "{ 'student_id': ?0, 'deleted': false, 'allocation_id': null }", sort = "{ 'started_at': -1 }")
    Page<QuizAttempt> findByStudentId(String studentId, Pageable pageable);

    @Query(value = "{ 'quiz_id': ?0, 'student_id': ?1, 'deleted': false, 'allocation_id': null }", sort = "{ 'attempt_number': -1 }")
    Optional<QuizAttempt> findLatestAttempt(String quizId, String studentId);

    @Query(value = "{ 'quiz_id': ?0, 'student_id': ?1, 'submitted_at': null, 'deleted': false, 'allocation_id': null }")
    Optional<QuizAttempt> findInProgressAttempt(String quizId, String studentId);

    @Query(value = "{ 'quiz_id': ?0, 'deleted': false, 'allocation_id': null }", sort = "{ 'submitted_at': -1 }")
    Page<QuizAttempt> findByQuizId(String quizId, Pageable pageable);

    Optional<QuizAttempt> findByIdAndDeletedFalse(String id);

    default Optional<QuizAttempt> findByIdAndNotDeleted(String id) {
        return findByIdAndDeletedFalse(id);
    }

    @Query(value = "{'quiz_id':?0,'student_id':?1,'deleted':false,'allocation_id':null}", count = true)
    int countByQuizIdAndStudentIdAndDeletedFalse(String quizId, String studentId);

    @Query(value = "{'quiz_id':?0,'deleted':false,'allocation_id':null}", count = true)
    int countByQuizIdAndDeletedFalse(String quizId);

    @Query(value = "{'quiz_id':?0,'is_passed':true,'deleted':false,'allocation_id':null}", count = true)
    int countByQuizIdAndIsPassedTrueAndDeletedFalse(String quizId);

    @Query(value = "{ 'quiz_id': ?0, 'student_id': ?1, 'submitted_at': { $ne: null }, 'deleted': false, 'allocation_id': null }", count = true)
    int countSubmittedAttempts(String quizId, String studentId);

    @Query(value = "{'quiz_id':?0,'student_id':?1,'is_passed':true,'deleted':false,'allocation_id':null}", exists = true)
    boolean existsByQuizIdAndStudentIdAndIsPassedTrueAndDeletedFalse(String quizId, String studentId);

    @Query(value = "{ 'quiz_id': { $in: ?0 }, 'student_id': ?1, 'submitted_at': null, 'deleted': false, 'allocation_id': null }", fields = "{ 'quiz_id': 1 }")
    List<QuizAttempt> findInProgressAttemptsForQuizIds(List<String> quizIds, String studentId);

    @Query(value = "{ 'quiz_id': { $in: ?0 }, 'student_id': ?1, 'submitted_at': { $ne: null }, 'deleted': false, 'allocation_id': null }", fields = "{ 'quiz_id': 1 }")
    List<QuizAttempt> findSubmittedAttemptsForQuizIds(List<String> quizIds, String studentId);

    @Query(value = "{ 'quiz_id': { $in: ?0 }, 'student_id': ?1, 'submitted_at': { $ne: null }, 'deleted': false, 'allocation_id': null }", fields = "{ 'quiz_id': 1, 'score': 1, 'is_passed': 1 }")
    List<QuizAttempt> findSubmittedAttemptsWithScoreForQuizIds(List<String> quizIds, String studentId);

    default int countByQuizIdAndStudentId(String quizId, String studentId) {
        return countByQuizIdAndStudentIdAndDeletedFalse(quizId, studentId);
    }

    default int countByQuizId(String quizId) {
        return countByQuizIdAndDeletedFalse(quizId);
    }

    default int countPassedByQuizId(String quizId) {
        return countByQuizIdAndIsPassedTrueAndDeletedFalse(quizId);
    }

    default boolean hasPassedAttempt(String quizId, String studentId) {
        return existsByQuizIdAndStudentIdAndIsPassedTrueAndDeletedFalse(quizId, studentId);
    }

    default List<String> findQuizIdsWithInProgressAttempt(List<String> quizIds, String studentId) {
        return findInProgressAttemptsForQuizIds(quizIds, studentId).stream()
                .map(QuizAttempt::getQuizId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
    }
}
