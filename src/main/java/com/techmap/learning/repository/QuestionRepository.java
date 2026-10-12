package com.techmap.learning.repository;

import com.techmap.learning.entity.Question;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Repository
public interface QuestionRepository extends MongoRepository<Question, String> {

  List<Question> findByQuizIdAndDeletedFalseOrderByOrderIndexAsc(String quizId);

  Optional<Question> findByIdAndQuizIdAndDeletedFalse(String id, String quizId);

  List<Question> findByIdInAndDeletedFalse(List<String> ids);

  Optional<Question> findByIdAndDeletedFalse(String id);

  default List<Question> findByQuizIdAndDeletedFalse(String quizId) {
    return findByQuizIdAndDeletedFalseOrderByOrderIndexAsc(quizId);
  }

  default Integer findMaxOrderIndexByQuizId(String quizId) {
    return findByQuizIdAndDeletedFalseOrderByOrderIndexAsc(quizId).stream()
        .map(Question::getOrderIndex)
        .filter(order -> order != null)
        .max(Comparator.naturalOrder())
        .orElse(null);
  }

  default List<Question> findAllByIdInAndDeletedFalse(List<String> ids) {
    return findByIdInAndDeletedFalse(ids);
  }
}
