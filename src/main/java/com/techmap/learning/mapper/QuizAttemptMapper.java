package com.techmap.learning.mapper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.learning.entity.AttemptAnswer;
import com.techmap.learning.entity.Option;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.dto.response.AnswerPayloadResponse;
import com.techmap.learning.dto.response.AttemptAnswerResponse;
import com.techmap.learning.dto.response.GetQuizAttemptActiveResponse;
import com.techmap.learning.dto.response.OptionAttemptResponse;
import com.techmap.learning.dto.response.QuestionAttemptResponse;
import com.techmap.learning.dto.response.QuizAttemptResponse;
import com.techmap.learning.dto.response.QuizAttemptStatusResponse;
import com.techmap.learning.dto.response.QuizAttemptSummaryResponse;
import com.techmap.learning.dto.response.QuizAvailableResponse;
import com.techmap.learning.dto.response.enums.EStatusTakeQuiz;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Manual mapper utility for QuizAttempt entity conversions.
 */
@Component
public class QuizAttemptMapper {

  /**
   * Convert QuizAttempt entity to full QuizAttemptResponse.
   *
   * @param attempt        the quiz attempt entity
   * @param includeAnswers whether to include answer details
   * @return QuizAttemptResponse DTO
   */
  public QuizAttemptResponse toResponse(QuizAttempt attempt, boolean includeAnswers) {
    if (attempt == null) {
      return null;
    }

    QuizAttemptResponse.QuizAttemptResponseBuilder builder = QuizAttemptResponse.builder()
        .id(attempt.getId())
        .studentId(attempt.getStudentId())
        .studentName(attempt.getStudentName())
        .quizId(attempt.getQuiz() != null ? attempt.getQuiz().getId() : null)
        .allocationId(attempt.getAllocationId())
        .effectiveDeadlineAt(attempt.getEffectiveDeadlineAt()).late(attempt.getLate())
        .roadmapVersionId(attempt.getRoadmapVersionId())
        .logicalActivityId(attempt.getLogicalActivityId())
        .placementId(attempt.getPlacementId())
        .quizTitle(attempt.getQuiz() != null ? attempt.getQuiz().getTitle() : null)
        .score(attempt.getScore())
        .completionTime(formatCompletionTime(attempt.getCompletionTimeSeconds()))
        .completionTimeSeconds(attempt.getCompletionTimeSeconds())
        .attemptNumber(attempt.getAttemptNumber())
        .isPassed(attempt.getIsPassed())
        .gradingStatus(responseGradingStatus(attempt))
        .passingScore(attempt.getPassingScoreSnapshot() != null ? attempt.getPassingScoreSnapshot()
            : attempt.getQuiz() == null || attempt.getQuiz().getPassingScore() == null ? 80 : attempt.getQuiz().getPassingScore())
        .creditConsumed(attempt.getCreditConsumed())
        .startedAt(attempt.getStartedAt())
        .submittedAt(attempt.getSubmittedAt())
        .createdAt(attempt.getCreatedAt());

    if (includeAnswers && attempt.getSubmittedAt() != null && attempt.getAnswers() != null) {
      builder.answers(attempt.getAnswers().stream()
          .map(this::toAnswerResponse)
          .collect(Collectors.toList()));
    }

    return builder.build();
  }

  /**
   * Convert QuizAttempt entity to full QuizAttemptResponse with answers.
   *
   * @param attempt the quiz attempt entity
   * @return QuizAttemptResponse DTO with answers
   */
  public QuizAttemptResponse toResponse(QuizAttempt attempt) {
    return toResponse(attempt, true);
  }

  /**
   * Convert QuizAttempt entity to summary response (for lists).
   *
   * @param attempt the quiz attempt entity
   * @return QuizAttemptSummaryResponse DTO
   */
  public QuizAttemptSummaryResponse toSummaryResponse(QuizAttempt attempt) {
    if (attempt == null) {
      return null;
    }
    return QuizAttemptSummaryResponse.builder()
        .id(attempt.getId())
        .studentId(attempt.getStudentId())
        .studentName(attempt.getStudentName())
        .quizId(attempt.getQuiz() != null ? attempt.getQuiz().getId() : null)
        .allocationId(attempt.getAllocationId())
        .roadmapVersionId(attempt.getRoadmapVersionId())
        .logicalActivityId(attempt.getLogicalActivityId())
        .placementId(attempt.getPlacementId())
        .quizTitle(attempt.getQuiz() != null ? attempt.getQuiz().getTitle() : null)
        .score(attempt.getScore())
        .completionTime(formatCompletionTime(attempt.getCompletionTimeSeconds()))
        .attemptNumber(attempt.getAttemptNumber())
        .isPassed(attempt.getIsPassed())
        .gradingStatus(responseGradingStatus(attempt))
        .startedAt(attempt.getStartedAt())
        .submittedAt(attempt.getSubmittedAt())
        .build();
  }

  /**
   * Convert AttemptAnswer entity to AttemptAnswerResponse.
   * Includes question details for display.
   *
   * @param answer the attempt answer entity
   * @return AttemptAnswerResponse DTO
   */
  public AttemptAnswerResponse toAnswerResponse(AttemptAnswer answer) {
    if (answer == null) {
      return null;
    }

    AttemptAnswerResponse.AttemptAnswerResponseBuilder builder = AttemptAnswerResponse.builder()
        .id(answer.getId())
        .questionId(answer.getQuestion() != null ? answer.getQuestion().getId() : null)
        .questionText(answer.getQuestion() != null ? answer.getQuestion().getQuestionText() : null)
        .questionImageUrl(answer.getQuestion() != null ? answer.getQuestion().getImageUrl() : null)
        .isCorrect(answer.getIsCorrect())
        .maxPoints(answer.getMaxPoints())
        .earnedPoints(answer.getEarnedPoints())
        .aiFeedback(answer.getAiFeedback())
        .answerStatus(answer.getAnswerStatus())
        .selectedOptionId(answer.getSelectedOption() != null ? answer.getSelectedOption().getId() : null);

    // Set user answer (either option text or text answer)
    if (answer.getSelectedOption() != null) {
      builder.userAnswer(answer.getSelectedOption().getOptionText());
      builder.userAnswerImageUrl(answer.getSelectedOption().getImageUrl());
    } else if (answer.getTextAnswer() != null) {
      builder.userAnswer(answer.getTextAnswer());
    }

    // Include correct answer and explanation for review
    if (answer.getQuestion() != null) {
      // For MULTIPLE_CHOICE/TRUE_FALSE, derive correct answer from the option marked isCorrect
      // to avoid stale denormalized data. Fall back to the stored correctAnswer for SHORT_ANSWER.
      String correctAnswerText = null;
      if (answer.getQuestion().getOptions() != null) {
        correctAnswerText = answer.getQuestion().getOptions().stream()
            .filter(opt -> !Boolean.TRUE.equals(opt.getDeleted()) && Boolean.TRUE.equals(opt.getIsCorrect()))
            .map(Option::getOptionText)
            .findFirst()
            .orElse(null);
      }
      if (correctAnswerText == null) {
        correctAnswerText = answer.getQuestion().getCorrectAnswer();
      }
      if (answer.getQuestion().getOptions() != null) {
        builder.correctAnswerImageUrl(answer.getQuestion().getOptions().stream()
            .filter(opt -> !Boolean.TRUE.equals(opt.getDeleted()) && Boolean.TRUE.equals(opt.getIsCorrect()))
            .map(Option::getImageUrl)
            .filter(java.util.Objects::nonNull)
            .findFirst()
            .orElse(null));
      }
      builder.correctAnswer(correctAnswerText);
      builder.explanation(answer.getQuestion().getExplanation());
    }

    return builder.build();
  }

  private String responseGradingStatus(QuizAttempt attempt) {
    if (attempt.getSubmittedAt() != null) return "SUBMITTED";
    if ("GRADING_CLAIMED".equals(attempt.getGradingStatus())) return "AI_PENDING";
    return attempt.getGradingStatus() == null ? "IN_PROGRESS" : attempt.getGradingStatus();
  }

  /**
   * Convert list of QuizAttempt entities to summary responses.
   *
   * @param attempts list of quiz attempt entities
   * @return list of QuizAttemptSummaryResponse DTOs
   */
  public List<QuizAttemptSummaryResponse> toSummaryResponseList(List<QuizAttempt> attempts) {
    if (attempts == null) {
      return Collections.emptyList();
    }
    return attempts.stream()
        .map(this::toSummaryResponse)
        .collect(Collectors.toList());
  }

  /**
   * Format completion time in seconds to "mm:ss" string format.
   *
   * @param seconds completion time in seconds
   * @return formatted string "mm:ss" or null if seconds is null
   */
  public String formatCompletionTime(Integer seconds) {
    if (seconds == null) {
      return null;
    }
    int minutes = seconds / 60;
    int secs = seconds % 60;
    return String.format("%d:%02d", minutes, secs);
  }

  // ==================== New Frontend-Aligned Mapping Methods
  // ====================

  private static final ObjectMapper objectMapper = new ObjectMapper();

  /**
   * Convert QuizAttempt to QuizAttemptStatusResponse (full attempt state for
   * frontend).
   * Questions are stripped of correctAnswer, explanation, and isCorrect.
   */
  public QuizAttemptStatusResponse toAttemptStatusResponse(QuizAttempt attempt) {
    if (attempt == null) {
      return null;
    }

    Quiz quiz = attempt.getQuiz();

    // Build student-safe quiz DTO
    QuizAvailableResponse quizDto = QuizAvailableResponse.builder()
        .id(quiz.getId())
        .title(quiz.getTitle())
        .description(quiz.getDescription())
        .teacherId(quiz.getTeacherId())
        .roadmapId(quiz.getRoadmapId())
        .roadmapName("")
        .visible(quiz.getVisible())
        .startDate(quiz.getStartDate())
        .endDate(quiz.getEndDate())
        .questionCount(quiz.getQuestions() != null
            ? (int) quiz.getQuestions().stream().filter(q -> !Boolean.TRUE.equals(q.getDeleted())).count()
            : 0)
        .durationMinutes(quiz.getDurationMinutes())
        .passingScore(quiz.getPassingScore() == null ? 80 : quiz.getPassingScore())
        .maxAttempts(quiz.getMaxAttempts())
        .createdAt(quiz.getCreatedAt())
        .updatedAt(quiz.getUpdatedAt())
        .build();

    // Build student-safe questions (no correctAnswer, explanation, isCorrect)
    List<QuestionAttemptResponse> questionDtos = new ArrayList<>();
    if (quiz.getQuestions() != null) {
      questionDtos = quiz.getQuestions().stream()
          .filter(q -> !Boolean.TRUE.equals(q.getDeleted()))
          .sorted((a, b) -> {
            Integer orderA = a.getOrderIndex() != null ? a.getOrderIndex() : 0;
            Integer orderB = b.getOrderIndex() != null ? b.getOrderIndex() : 0;
            return orderA.compareTo(orderB);
          })
          .map(this::toQuestionAttemptResponse)
          .collect(Collectors.toList());
    }

    // Calculate time remaining
    long timeRemaining = 0;
    if (quiz.getDurationMinutes() != null && attempt.getStartedAt() != null) {
      long elapsedSeconds = ChronoUnit.SECONDS.between(attempt.getStartedAt(), LocalDateTime.now());
      long totalSeconds = quiz.getDurationMinutes() * 60L;
      timeRemaining = Math.max(0, totalSeconds - elapsedSeconds);
    }

    // Parse saved answers from JSON
    Map<String, AnswerPayloadResponse> answersMap = parseSavedAnswers(attempt.getSavedAnswersJson());

    // Parse flagged question IDs from JSON
    List<String> flaggedIds = parseFlaggedQuestionIds(attempt.getFlaggedQuestionIdsJson());

    return QuizAttemptStatusResponse.builder()
        .attemptId(attempt.getId())
        .attemptNumber(attempt.getAttemptNumber())
        .attemptStatus(attempt.getSubmittedAt() != null ? "SUBMITTED"
            : "AI_PENDING".equals(attempt.getGradingStatus()) || "CREDIT_PENDING".equals(attempt.getGradingStatus())
                || "GRADING_CLAIMED".equals(attempt.getGradingStatus()) ? "GRADING" : "IN_PROGRESS")
        .allocationId(attempt.getAllocationId())
        .roadmapVersionId(attempt.getRoadmapVersionId())
        .logicalActivityId(attempt.getLogicalActivityId())
        .placementId(attempt.getPlacementId())
        .quiz(quizDto)
        .questions(questionDtos)
        .currentQuestionIndex(attempt.getCurrentQuestionIndex() != null ? attempt.getCurrentQuestionIndex() : 0)
        .answers(answersMap)
        .flaggedQuestionIds(flaggedIds)
        .startTime(attempt.getStartedAt() != null ? attempt.getStartedAt().toString() : null)
        .timeRemaining(timeRemaining)
        .gradingStatus(attempt.getGradingStatus() == null ? (attempt.getSubmittedAt() == null ? "IN_PROGRESS" : "SUBMITTED") : attempt.getGradingStatus())
        .passingScore(attempt.getPassingScoreSnapshot() != null ? attempt.getPassingScoreSnapshot()
            : quiz.getPassingScore() == null ? 80 : quiz.getPassingScore())
        .build();
  }

  /**
   * Convert Question entity to student-safe QuestionAttemptResponse.
   */
  public QuestionAttemptResponse toQuestionAttemptResponse(Question question) {
    if (question == null) {
      return null;
    }

    List<OptionAttemptResponse> optionDtos = new ArrayList<>();
    if (question.getOptions() != null) {
      optionDtos = question.getOptions().stream()
          .filter(opt -> !Boolean.TRUE.equals(opt.getDeleted()))
          .sorted((a, b) -> {
            Integer orderA = a.getOrderIndex() != null ? a.getOrderIndex() : 0;
            Integer orderB = b.getOrderIndex() != null ? b.getOrderIndex() : 0;
            return orderA.compareTo(orderB);
          })
          .map(this::toOptionAttemptResponse)
          .collect(Collectors.toList());
    }

    return QuestionAttemptResponse.builder()
        .id(question.getId())
        .questionText(question.getQuestionText())
        .questionType(question.getQuestionType())
        .orderIndex(question.getOrderIndex())
        .codeSnippet(question.getCodeSnippet())
        .imageUrl(question.getImageUrl())
        .points(question.getPoints())
        .options(optionDtos)
        .build();
  }

  /**
   * Convert Option entity to student-safe OptionAttemptResponse.
   * MUST NOT include isCorrect.
   */
  public OptionAttemptResponse toOptionAttemptResponse(Option option) {
    if (option == null) {
      return null;
    }
    return OptionAttemptResponse.builder()
        .id(option.getId())
        .optionText(option.getOptionText())
        .imageUrl(option.getImageUrl())
        .orderIndex(option.getOrderIndex())
        .build();
  }

  /**
   * Build a GetQuizAttemptActiveResponse for RESUME mode.
   */
  public GetQuizAttemptActiveResponse toActiveResponseResume(QuizAttempt attempt) {
    return GetQuizAttemptActiveResponse.builder()
        .mode(EStatusTakeQuiz.CONTINUE)
        .quizAttemptStatus(toAttemptStatusResponse(attempt))
        .build();
  }

  /**
   * Build a GetQuizAttemptActiveResponse for NEW mode (no active attempt).
   */
  public GetQuizAttemptActiveResponse toActiveResponseNew() {
    return GetQuizAttemptActiveResponse.builder()
        .mode(EStatusTakeQuiz.START)
        .build();
  }

  // ==================== JSON Helpers ====================

  public Map<String, AnswerPayloadResponse> parseSavedAnswers(String json) {
    if (json == null || json.isBlank()) {
      return new HashMap<>();
    }
    try {
      return objectMapper.readValue(json, new TypeReference<Map<String, AnswerPayloadResponse>>() {
      });
    } catch (JsonProcessingException e) {
      return new HashMap<>();
    }
  }

  public List<String> parseFlaggedQuestionIds(String json) {
    if (json == null || json.isBlank()) {
      return new ArrayList<>();
    }
    try {
      return objectMapper.readValue(json, new TypeReference<List<String>>() {
      });
    } catch (JsonProcessingException e) {
      return new ArrayList<>();
    }
  }

  public String toJson(Object obj) {
    if (obj == null) {
      return null;
    }
    try {
      return objectMapper.writeValueAsString(obj);
    } catch (JsonProcessingException e) {
      return null;
    }
  }
}
