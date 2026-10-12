package com.techmap.learning.repository;

import com.techmap.learning.entity.Option;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OptionRepository extends JpaRepository<Option, String> {

  /**
   * Find all non-deleted options for a question.
   *
   * @param questionId the question ID
   * @return list of options ordered by orderIndex
   */
  @Query("SELECT o FROM Option o WHERE o.question.id = :questionId AND o.deleted = false ORDER BY o.orderIndex ASC")
  List<Option> findByQuestionIdAndDeletedFalse(@Param("questionId") String questionId);

  /**
   * Delete all options for a question (hard delete).
   * Used when changing question type from MULTIPLE_CHOICE/TRUE_FALSE to
   * SHORT_ANSWER.
   *
   * @param questionId the question ID
   */
  @Modifying
  @Query("DELETE FROM Option o WHERE o.question.id = :questionId")
  void deleteByQuestionId(@Param("questionId") String questionId);

  /**
   * Soft delete all options for a question.
   * Sets deleted=true, deletedAt, and deletedBy for all options of the question.
   *
   * @param questionId the question ID
   * @param deletedBy  the user performing the deletion
   */
  @Modifying
  @Query("UPDATE Option o SET o.deleted = true, o.deletedAt = CURRENT_TIMESTAMP, o.deletedBy = :deletedBy " +
      "WHERE o.question.id = :questionId AND o.deleted = false")
  void softDeleteByQuestionId(@Param("questionId") String questionId, @Param("deletedBy") String deletedBy);
}


