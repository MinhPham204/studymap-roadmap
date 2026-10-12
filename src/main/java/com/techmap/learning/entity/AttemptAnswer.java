package com.techmap.learning.entity;

import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.Transient;
import org.springframework.data.mongodb.core.mapping.Field;

/**
 * Embedded answer model stored inside a quiz attempt.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AttemptAnswer extends BaseModel {

  @Transient
  @ToString.Exclude
  @EqualsAndHashCode.Exclude
  QuizAttempt attempt;

  @Field("question")
  Question question;

  @Field("selected_option")
  Option selectedOption;

  @Field("text_answer")
  String textAnswer;

  @Field("is_correct")
  @Builder.Default
  Boolean isCorrect = false;
}
