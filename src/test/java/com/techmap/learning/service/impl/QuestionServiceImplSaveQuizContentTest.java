package com.techmap.learning.service.impl;

import com.techmap.learning.dto.request.SaveQuizContentRequest;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.enums.QuestionType;
import com.techmap.learning.mapper.QuizMapper;
import com.techmap.learning.repository.QuestionRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuestionServiceImplSaveQuizContentTest {
    private final QuizRepository quizzes = mock(QuizRepository.class);
    private final QuestionRepository questions = mock(QuestionRepository.class);
    private final RoadmapAssetMutationGuard usageGuard = mock(RoadmapAssetMutationGuard.class);
    private final QuizMapper quizMapper = mock(QuizMapper.class);
    private final QuestionServiceImpl service = new QuestionServiceImpl(quizzes, questions, usageGuard, quizMapper);

    @Test
    void savesQuizMetadataQuestionAndOptionIllustrationFromOnePayload() throws Exception {
        Quiz quiz = new Quiz(); quiz.setId("quiz-1"); quiz.setTeacherId("teacher-1"); quiz.setVisible(false);
        when(quizzes.findByIdAndNotDeleted("quiz-1")).thenReturn(Optional.of(quiz));
        when(usageGuard.isMutable(any(), any())).thenReturn(true);
        when(questions.findByQuizIdAndDeletedFalse("quiz-1")).thenReturn(List.of());
        when(quizzes.save(any(Quiz.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(questions.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        when(quizMapper.toDetailResponse(any(Quiz.class))).thenReturn(null);

        var request = SaveQuizContentRequest.builder().title("Edited").durationMinutes(12)
                .questions(List.of(SaveQuizContentRequest.QuestionContent.builder()
                        .questionText("Prompt").questionType(QuestionType.MULTIPLE_CHOICE).points(2)
                        .options(List.of(
                                SaveQuizContentRequest.OptionContent.builder().optionText("A").isCorrect(true)
                                        .imageUrl("/file/answer-a/download").build(),
                                SaveQuizContentRequest.OptionContent.builder().optionText("B").isCorrect(false).build()))
                        .build())).build();

        var response = service.saveQuizContent("quiz-1", request, "teacher-1");

        assertThat(response.questions()).hasSize(1);
        assertThat(response.questions().get(0).getOptions()).extracting("imageUrl")
                .containsExactly("/file/answer-a/download", null);
        assertThat(quiz.getTitle()).isEqualTo("Edited");
        assertThat(quiz.getId()).isEqualTo("quiz-1");
        verify(quizzes).save(quiz);
        verify(questions).saveAll(anyList());
        assertThat(QuestionServiceImpl.class.getMethod("saveQuizContent", String.class,
                SaveQuizContentRequest.class, String.class).getAnnotation(Transactional.class).transactionManager())
                .isEqualTo("mongoTransactionManager");
    }

    @Test
    void rejectsDuplicateQuestionIdsBeforeAnyWrite() {
        Quiz quiz = new Quiz(); quiz.setId("quiz-1"); quiz.setTeacherId("teacher-1"); quiz.setVisible(false);
        when(quizzes.findByIdAndNotDeleted("quiz-1")).thenReturn(Optional.of(quiz));
        when(usageGuard.isMutable(any(), any())).thenReturn(true);
        when(questions.findByQuizIdAndDeletedFalse("quiz-1")).thenReturn(List.of());
        var question = SaveQuizContentRequest.QuestionContent.builder().id("same-id").questionText("Prompt")
                .questionType(QuestionType.SHORT_ANSWER).correctAnswer("Answer").options(List.of()).build();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.saveQuizContent("quiz-1",
                SaveQuizContentRequest.builder().title("Edited").questions(List.of(question, question)).build(), "teacher-1"))
                .isInstanceOf(RuntimeException.class);

        verify(quizzes, never()).save(any());
        verify(questions, never()).saveAll(anyList());
    }
}
