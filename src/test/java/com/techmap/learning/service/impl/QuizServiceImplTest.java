package com.techmap.learning.service.impl;

import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.QuizFilterParams;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.dto.response.QuizListResponse;
import com.techmap.learning.dto.response.enums.EStatusTakeQuiz;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.exception.AppException;
import com.techmap.learning.exception.ErrorCode;
import com.techmap.learning.mapper.QuizMapper;
import com.techmap.learning.repository.QuizAttemptRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuizServiceImplTest {

  @Mock
  private QuizRepository quizRepository;

  @Mock
  private QuizAttemptRepository quizAttemptRepository;

  @Mock
  private QuizMapper quizMapper;

  @Mock
  private RoadMapRepository roadMapRepository;

  @InjectMocks
  private QuizServiceImpl quizService;

  @Test
  void createQuiz_enrichesRoadmapNameUsingLocalRoadmapLookup() {
    String teacherId = "teacher-1";
    String roadmapId = "roadmap-1";

    CreateQuizRequest request = CreateQuizRequest.builder()
        .title("Java Basics Quiz")
        .roadmapId(roadmapId)
        .build();

    RoadMap roadMap = RoadMap.builder()
        .ownerId(teacherId)
        .name("Java Roadmap")
        .build();
    roadMap.setId(roadmapId);

    Quiz mappedQuiz = Quiz.builder()
        .title("Java Basics Quiz")
        .roadmapId(roadmapId)
        .build();

    QuizDetailResponse mappedResponse = QuizDetailResponse.builder()
        .id("quiz-1")
        .roadmapId(roadmapId)
        .build();

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadMap));
    when(quizMapper.toEntity(request)).thenReturn(mappedQuiz);
    when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> {
      Quiz savedQuiz = invocation.getArgument(0);
      savedQuiz.setId("quiz-1");
      return savedQuiz;
    });
    when(quizMapper.toDetailResponse(any(Quiz.class))).thenReturn(mappedResponse);

    QuizDetailResponse result = quizService.createQuiz(request, teacherId);

    ArgumentCaptor<Quiz> captor = ArgumentCaptor.forClass(Quiz.class);
    verify(quizRepository).save(captor.capture());
    assertThat(captor.getValue().getTeacherId()).isEqualTo(teacherId);
    assertThat(result.getRoadmapName()).isEqualTo("Java Roadmap");
    verify(roadMapRepository, times(2)).findByIdAndIsDeletedFalse(roadmapId);
  }

  @Test
  void getAvailableQuizzes_usesLocalRoadmapAccessAndMarksContinueStatus() {
    String studentId = "student-1";
    String roadmapId = "roadmap-1";
    Pageable pageable = PageRequest.of(0, 10, Sort.by("title").ascending());

    RoadMap roadMap = RoadMap.builder()
        .name("Backend Roadmap")
        .nodes(List.of(Node.builder().nodeId("node-1").label("Node 1").build()))
        .build();
    roadMap.setId(roadmapId);

    Quiz quiz = Quiz.builder()
        .title("REST Quiz")
        .roadmapId(roadmapId)
        .visible(true)
        .startDate(LocalDateTime.now().minusDays(1))
        .endDate(LocalDateTime.now().plusDays(1))
        .build();
    quiz.setId("quiz-1");

    QuizDetailResponse detailResponse = QuizDetailResponse.builder()
        .id("quiz-1")
        .roadmapId(roadmapId)
        .build();

    when(roadMapRepository.findByPermissions_UserIdAndIsDeletedFalse(studentId)).thenReturn(List.of(roadMap));
    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadMap));
    when(quizRepository.findByRoadmapIdInAndDeletedFalseAndVisibleTrue(List.of(roadmapId)))
        .thenReturn(List.of(quiz));
    when(quizRepository.findByNodeIdInAndDeletedFalseAndVisibleTrue(List.of("node-1")))
        .thenReturn(List.of());
    when(quizMapper.toDetailResponse(quiz)).thenReturn(detailResponse);
    when(roadMapRepository.findAllById(anyIterable())).thenReturn(List.of(roadMap));
    when(quizAttemptRepository.findQuizIdsWithInProgressAttempt(List.of("quiz-1"), studentId))
        .thenReturn(List.of("quiz-1"));

    QuizListResponse result = quizService.getAvailableQuizzes(studentId, roadmapId, null, pageable);

    assertThat(result.getData()).hasSize(1);
    assertThat(result.getData().getFirst().getRoadmapName()).isEqualTo("Backend Roadmap");
    assertThat(result.getData().getFirst().getStatusTakeQuiz()).isEqualTo(EStatusTakeQuiz.CONTINUE);
    assertThat(result.getTotalElements()).isEqualTo(1);
  }

  @Test
  void createQuiz_rejectsNodeOutsideRoadmap() {
    String teacherId = "teacher-1";
    String roadmapId = "roadmap-1";

    CreateQuizRequest request = CreateQuizRequest.builder()
        .title("Java Basics Quiz")
        .roadmapId(roadmapId)
        .nodeId("node-outside")
        .build();

    RoadMap roadMap = RoadMap.builder()
        .ownerId(teacherId)
        .name("Java Roadmap")
        .nodes(List.of(Node.builder().nodeId("node-1").label("Node 1").build()))
        .build();
    roadMap.setId(roadmapId);

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadMap));
    when(roadMapRepository.findAll()).thenReturn(List.of(roadMap));

    assertThatThrownBy(() -> quizService.createQuiz(request, teacherId))
        .isInstanceOf(AppException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.QUIZ_NODE_NOT_FOUND);

    verify(quizRepository, never()).save(any(Quiz.class));
  }

  @Test
  void getMyQuizzes_usesRepositoryLevelFiltersIncludingRoadmap() {
    String teacherId = "teacher-1";
    String roadmapId = "roadmap-1";
    Pageable pageable = PageRequest.of(0, 10, Sort.by("createdAt").descending());
    Quiz quiz = Quiz.builder()
        .title("REST Quiz")
        .roadmapId(roadmapId)
        .teacherId(teacherId)
        .visible(true)
        .build();
    quiz.setId("quiz-1");

    QuizDetailResponse detailResponse = QuizDetailResponse.builder()
        .id("quiz-1")
        .roadmapId(roadmapId)
        .build();

    RoadMap roadMap = RoadMap.builder()
        .ownerId(teacherId)
        .name("Backend Roadmap")
        .build();
    roadMap.setId(roadmapId);

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadMap));
    when(quizRepository.findByRoadmapIdInAndDeletedFalse(List.of(roadmapId)))
        .thenReturn(List.of(quiz));
    when(quizMapper.toDetailResponse(quiz)).thenReturn(detailResponse);
    when(roadMapRepository.findAllById(anyIterable())).thenReturn(List.of());

    QuizListResponse result = quizService.getMyQuizzes(
        teacherId,
        QuizFilterParams.builder()
            .roadmapId(roadmapId)
            .visible(true)
            .search("REST")
            .build(),
        pageable);

    assertThat(result.getData()).hasSize(1);
    verify(quizRepository).findByRoadmapIdInAndDeletedFalse(List.of(roadmapId));
    verify(quizRepository, times(0)).findByTeacherIdAndDeletedFalse(teacherId);
  }
}
