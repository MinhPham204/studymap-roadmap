package com.techmap.learning.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import com.techmap.learning.entity.AttemptAnswer;
import com.techmap.learning.entity.Option;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.QuizAttempt;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class QuizAttemptMapperImageTest {
  @Test
  void mapsQuestionSelectedAndCorrectOptionImagesFromAttemptSnapshot() {
    Option selected = Option.builder().optionText("Wrong choice")
        .imageUrl("/file/selected-image/download").isCorrect(false).build();
    selected.setId("selected");
    Option correct = Option.builder().optionText("Right choice")
        .imageUrl("/file/correct-image/download").isCorrect(true).build();
    correct.setId("correct");
    Question snapshotQuestion = Question.builder().questionText("Which image is correct?")
        .imageUrl("/file/question-image/download").options(List.of(selected, correct)).build();
    snapshotQuestion.setId("question-1");
    AttemptAnswer answer = AttemptAnswer.builder().question(snapshotQuestion).selectedOption(selected).isCorrect(false).build();

    var response = new QuizAttemptMapper().toAnswerResponse(answer);

    assertThat(response.getQuestionImageUrl()).isEqualTo("/file/question-image/download");
    assertThat(response.getUserAnswerImageUrl()).isEqualTo("/file/selected-image/download");
    assertThat(response.getCorrectAnswerImageUrl()).isEqualTo("/file/correct-image/download");
  }

  @Test
  void answerImagesAreOnlyIncludedInSubmittedAttemptResults() {
    Question snapshotQuestion = Question.builder().imageUrl("/file/question-image/download")
        .options(List.of(Option.builder().optionText("Answer")
            .imageUrl("/file/answer-image/download").isCorrect(true).build())).build();
    AttemptAnswer answer = AttemptAnswer.builder().question(snapshotQuestion).isCorrect(true).build();
    QuizAttempt inProgress = QuizAttempt.builder().answers(List.of(answer)).build();
    QuizAttempt submitted = QuizAttempt.builder().answers(List.of(answer)).submittedAt(LocalDateTime.now()).build();
    QuizAttemptMapper mapper = new QuizAttemptMapper();

    assertThat(mapper.toResponse(inProgress, true).getAnswers()).isNull();
    assertThat(mapper.toResponse(submitted, true).getAnswers()).hasSize(1);
    assertThat(mapper.toResponse(submitted, true).getAnswers().get(0).getQuestionImageUrl())
        .isEqualTo("/file/question-image/download");
  }
}
