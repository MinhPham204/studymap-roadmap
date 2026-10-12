package com.techmap.learning.service.impl;

import com.techmap.learning.dto.response.QuizAttemptStatusResponse;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.mapper.QuizAttemptMapper;
import com.techmap.learning.repository.QuizAttemptRepository;
import com.techmap.learning.repository.QuizRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuizAttemptServiceImplTest {

  @Mock
  private QuizRepository quizRepository;

  @Mock
  private QuizAttemptRepository quizAttemptRepository;

  @Mock
  private QuizAttemptMapper quizAttemptMapper;

  @InjectMocks
  private QuizAttemptServiceImpl quizAttemptService;

  @Test
  void startAttemptWithQuestions_returnsExistingAttemptWhenOneIsStillActive() {
    String quizId = "quiz-1";
    String studentId = "student-1";

    Quiz quiz = Quiz.builder()
        .title("Algorithms Quiz")
        .visible(true)
        .durationMinutes(30)
        .maxAttempts(3)
        .questions(List.of())
        .build();
    quiz.setId(quizId);

    QuizAttempt activeAttempt = QuizAttempt.builder()
        .studentId(studentId)
        .studentName("Student One")
        .attemptNumber(1)
        .startedAt(LocalDateTime.now().minusMinutes(5))
        .build();
    activeAttempt.setId("attempt-1");
    activeAttempt.setQuiz(quiz);

    QuizAttemptStatusResponse mappedResponse = QuizAttemptStatusResponse.builder()
        .attemptId("attempt-1")
        .attemptStatus("IN_PROGRESS")
        .build();

    when(quizRepository.findByIdAndNotDeleted(quizId)).thenReturn(Optional.of(quiz));
    when(quizAttemptRepository.findInProgressAttempt(quizId, studentId)).thenReturn(Optional.of(activeAttempt));
    when(quizAttemptMapper.toAttemptStatusResponse(activeAttempt)).thenReturn(mappedResponse);

    QuizAttemptStatusResponse result = quizAttemptService.startAttemptWithQuestions(quizId, studentId, "Student One");

    assertThat(result.getAttemptId()).isEqualTo("attempt-1");
    assertThat(result.getAttemptStatus()).isEqualTo("IN_PROGRESS");
    verify(quizAttemptRepository, never()).save(any(QuizAttempt.class));
  }
}
