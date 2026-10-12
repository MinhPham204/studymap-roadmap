package com.techmap.learning.repository;

import com.techmap.learning.entity.AttemptAnswer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AttemptAnswerRepository extends JpaRepository<AttemptAnswer, String> {

  /**
   * Find all answers for a specific quiz attempt.
   *
   * @param attemptId the attempt ID
   * @return list of answers for the attempt
   */
  List<AttemptAnswer> findByAttemptId(String attemptId);

  /**
   * Find all answers for a specific question across all attempts.
   * Useful for analytics on question performance.
   *
   * @param questionId the question ID
   * @return list of answers for the question
   */
  List<AttemptAnswer> findByQuestionId(String questionId);

  /**
   * Find answer for a specific question in a specific attempt.
   *
   * @param attemptId  the attempt ID
   * @param questionId the question ID
   * @return list of answers (should be single for non-multi-answer questions)
   */
  @Query("SELECT aa FROM AttemptAnswer aa WHERE aa.attempt.id = :attemptId " +
      "AND aa.question.id = :questionId")
  List<AttemptAnswer> findByAttemptIdAndQuestionId(
      @Param("attemptId") String attemptId,
      @Param("questionId") String questionId);

  /**
   * Count correct answers in an attempt.
   *
   * @param attemptId the attempt ID
   * @return count of correct answers
   */
  @Query("SELECT COUNT(aa) FROM AttemptAnswer aa WHERE aa.attempt.id = :attemptId " +
      "AND aa.isCorrect = true")
  int countCorrectAnswersByAttemptId(@Param("attemptId") String attemptId);

  /**
   * Count total answers in an attempt.
   *
   * @param attemptId the attempt ID
   * @return count of total answers
   */
  int countByAttemptId(String attemptId);

  /**
   * Delete all answers for a specific attempt.
   * Used when resetting or deleting an attempt.
   *
   * @param attemptId the attempt ID
   */
  void deleteByAttemptId(String attemptId);

  /**
   * Check if an answer exists for a specific question in an attempt.
   *
   * @param attemptId  the attempt ID
   * @param questionId the question ID
   * @return true if answer exists
   */
  @Query("SELECT CASE WHEN COUNT(aa) > 0 THEN true ELSE false END " +
      "FROM AttemptAnswer aa WHERE aa.attempt.id = :attemptId " +
      "AND aa.question.id = :questionId")
  boolean existsByAttemptIdAndQuestionId(
      @Param("attemptId") String attemptId,
      @Param("questionId") String questionId);
}


