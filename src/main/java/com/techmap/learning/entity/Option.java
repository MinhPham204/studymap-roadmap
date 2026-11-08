package com.techmap.learning.entity;

import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.Transient;
import org.springframework.data.mongodb.core.mapping.Field;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class Option extends BaseModel {

  @Field("question_id")
  String questionId;

  @Transient
  @ToString.Exclude
  @EqualsAndHashCode.Exclude
  Question question;

  @Field("option_text")
  String optionText;

  @Field("image_url")
  String imageUrl;

  @Field("is_correct")
  @Builder.Default
  Boolean isCorrect = false;

  @Field("order_index")
  Integer orderIndex;

  public void setQuestion(Question question) {
    this.question = question;
    this.questionId = question != null ? question.getId() : null;
  }
}
