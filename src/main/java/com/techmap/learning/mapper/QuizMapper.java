package com.techmap.learning.mapper;

import com.techmap.learning.entity.Quiz;
import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.UpdateQuizRequest;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.dto.response.QuizListResponse;
import com.techmap.learning.dto.response.QuizResponse;
import com.techmap.learning.dto.response.QuizSummaryResponse;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Manual mapper utility for Quiz entity conversions.
 */
@Component
public class QuizMapper {

  /**
   * Convert CreateQuizRequest to Quiz entity.
   * Note: teacherId must be set separately as it comes from JWT.
   *
   * @param request the create quiz request
   * @return Quiz entity (without teacherId)
   */
  public Quiz toEntity(CreateQuizRequest request) {
    if (request == null) {
      return null;
    }
    return Quiz.builder()
        .title(request.getTitle())
        .description(request.getDescription())
        .roadmapId(request.getRoadmapId())
        .nodeId(request.getNodeId())
        .visible(request.getVisible() != null ? request.getVisible() : false)
        .startDate(request.getStartDate())
        .endDate(request.getEndDate())
        .durationMinutes(request.getDurationMinutes())
        .passingScore(request.getPassingScore() != null ? request.getPassingScore() : 80)
        .maxAttempts(request.getMaxAttempts())
        .build();
  }

  /**
   * Convert Quiz entity to full QuizResponse.
   *
   * @param quiz the quiz entity
   * @return QuizResponse DTO
   */
  public QuizResponse toResponse(Quiz quiz) {
    if (quiz == null) {
      return null;
    }
    return QuizResponse.builder()
        .id(quiz.getId())
        .title(quiz.getTitle())
        .description(quiz.getDescription())
        .teacherId(quiz.getTeacherId())
        .roadmapId(quiz.getRoadmapId())
        .visible(quiz.getVisible())
        .startDate(quiz.getStartDate())
        .endDate(quiz.getEndDate())
        .durationMinutes(quiz.getDurationMinutes())
        .passingScore(effectivePassingScore(quiz))
        .maxAttempts(quiz.getMaxAttempts())
        .questionCount(quiz.getQuestions() != null ? quiz.getQuestions().size() : 0)
        .createdAt(quiz.getCreatedAt())
        .updatedAt(quiz.getUpdatedAt())
        .build();
  }

  /**
   * Convert Quiz entity to QuizSummaryResponse (minimal fields).
   *
   * @param quiz the quiz entity
   * @return QuizSummaryResponse DTO
   */
  public QuizSummaryResponse toSummaryResponse(Quiz quiz) {
    if (quiz == null) {
      return null;
    }
    return QuizSummaryResponse.builder()
        .id(quiz.getId())
        .title(quiz.getTitle())
        .visible(quiz.getVisible())
        .startDate(quiz.getStartDate())
        .endDate(quiz.getEndDate())
        .durationMinutes(quiz.getDurationMinutes())
        .passingScore(effectivePassingScore(quiz))
        .maxAttempts(quiz.getMaxAttempts())
        .questionCount(quiz.getQuestions() != null ? quiz.getQuestions().size() : 0)
        .createdAt(quiz.getCreatedAt())
        .build();
  }

  /**
   * Convert Quiz entity to QuizDetailResponse.
   * Questions are fetched separately via dedicated endpoint.
   *
   * @param quiz the quiz entity
   * @return QuizDetailResponse DTO with quiz details (without questions)
   */
  public QuizDetailResponse toDetailResponse(Quiz quiz) {
    if (quiz == null) {
      return null;
    }
    int questionCount = quiz.getQuestions() != null ? quiz.getQuestions().size() : 0;

    return QuizDetailResponse.builder()
        .knowledgeCheckPublicationId(quiz.getKnowledgeCheckPublicationId())
        .id(quiz.getId())
        .title(quiz.getTitle())
        .description(quiz.getDescription())
        .teacherId(quiz.getTeacherId())
        .roadmapId(quiz.getRoadmapId())
        .roadmapName("") // Enriched later via direct roadmap lookup in the service layer
        .nodeId(quiz.getNodeId())
        .visible(quiz.getVisible())
        .startDate(quiz.getStartDate())
        .endDate(quiz.getEndDate())
        .durationMinutes(quiz.getDurationMinutes())
        .maxAttempts(quiz.getMaxAttempts())
        .createdAt(quiz.getCreatedAt())
        .updatedAt(quiz.getUpdatedAt())
        .questionCount(questionCount)
        .build();
  }

  /**
   * Update Quiz entity from UpdateQuizRequest (only non-null fields).
   *
   * @param quiz    the quiz entity to update
   * @param request the update request
   */
  public void updateEntityFromRequest(Quiz quiz, UpdateQuizRequest request) {
    if (quiz == null || request == null) {
      return;
    }
    Optional.ofNullable(request.getTitle()).ifPresent(quiz::setTitle);
    Optional.ofNullable(request.getDescription()).ifPresent(quiz::setDescription);
    Optional.ofNullable(request.getRoadmapId()).ifPresent(quiz::setRoadmapId);
    Optional.ofNullable(request.getNodeId()).ifPresent(quiz::setNodeId);
    Optional.ofNullable(request.getStartDate()).ifPresent(quiz::setStartDate);
    Optional.ofNullable(request.getEndDate()).ifPresent(quiz::setEndDate);
    Optional.ofNullable(request.getDurationMinutes()).ifPresent(quiz::setDurationMinutes);
    Optional.ofNullable(request.getPassingScore()).ifPresent(quiz::setPassingScore);
    Optional.ofNullable(request.getMaxAttempts()).ifPresent(quiz::setMaxAttempts);
  }

  /**
   * Convert Quiz entity to student-safe QuizAvailableResponse.
   * Excludes answers and isCorrect fields.
   *
   * @param quiz the quiz entity
   * @return QuizAvailableResponse DTO
   */
  public com.techmap.learning.dto.response.QuizAvailableResponse toAvailableResponse(Quiz quiz) {
    if (quiz == null) {
      return null;
    }
    int questionCount = quiz.getQuestions() != null ? quiz.getQuestions().size() : 0;

    return com.techmap.learning.dto.response.QuizAvailableResponse.builder()
        .id(quiz.getId())
        .title(quiz.getTitle())
        .description(quiz.getDescription())
        .teacherId(quiz.getTeacherId())
        .roadmapId(quiz.getRoadmapId())
        .roadmapName("")
        .visible(quiz.getVisible())
        .startDate(quiz.getStartDate())
        .endDate(quiz.getEndDate())
        .questionCount(questionCount)
        .durationMinutes(quiz.getDurationMinutes())
        .passingScore(effectivePassingScore(quiz))
        .maxAttempts(quiz.getMaxAttempts())
        .createdAt(quiz.getCreatedAt())
        .updatedAt(quiz.getUpdatedAt())
        .build();
  }

  private int effectivePassingScore(Quiz quiz) {
    return quiz.getPassingScore() == null ? 80 : quiz.getPassingScore();
  }

  /**
   * Convert Page of Quiz entities to QuizListResponse.
   *
   * @param quizPage the paginated quiz result
   * @return QuizListResponse DTO with pagination metadata
   */
  public QuizListResponse toListResponse(Page<Quiz> quizPage) {
    if (quizPage == null) {
      return null;
    }
    List<QuizDetailResponse> quizResponses = quizPage.getContent().stream()
        .map(this::toDetailResponse)
        .toList();

    return QuizListResponse.builder()
        .data(quizResponses)
        .currentPage(quizPage.getNumber())
        .totalPages(quizPage.getTotalPages())
        .totalElements(quizPage.getTotalElements())
        .pageSize(quizPage.getSize())
        .hasNext(quizPage.hasNext())
        .hasPrevious(quizPage.hasPrevious())
        .build();
  }
}
