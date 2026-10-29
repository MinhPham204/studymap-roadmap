package com.techmap.learning.entity;

import com.techmap.learning.enums.QuestionType;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.Transient;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document(collection = "Question")
@CompoundIndexes({
    @CompoundIndex(name = "idx_question_quiz", def = "{'quiz_id': 1, 'deleted': 1, 'order_index': 1}")
})
public class Question extends BaseModel {

  @Builder.Default
  Boolean requiredBeforeSubmit = false;

  @Field("quiz_id")
  String quizId;

  @Transient
  @ToString.Exclude
  @EqualsAndHashCode.Exclude
  Quiz quiz;

  @Field("question_text")
  String questionText;

  @Field("question_type")
  QuestionType questionType;

  @Field("points")
  @Builder.Default
  Integer points = 1;

  @Field("order_index")
  Integer orderIndex;

  @Field("code_snippet")
  String codeSnippet;

  @Field("image_url")
  String imageUrl;

  @Field("explanation")
  String explanation;

  @Field("correct_answer")
  String correctAnswer;

  @Field("options")
  @Builder.Default
  @ToString.Exclude
  @EqualsAndHashCode.Exclude
  List<Option> options = new ArrayList<>();

  public void setQuiz(Quiz quiz) {
    this.quiz = quiz;
    this.quizId = quiz != null ? quiz.getId() : null;
  }

  public void addOption(Option option) {
    if (option == null) {
      return;
    }
    options.removeIf(existing -> existing.getId() != null && existing.getId().equals(option.getId()));
    options.add(option);
    option.setQuestion(this);
  }

  public void removeOption(Option option) {
    if (option == null) {
      return;
    }
    options.removeIf(existing -> existing.getId() != null && existing.getId().equals(option.getId()));
    option.setQuestion(null);
  }
}
