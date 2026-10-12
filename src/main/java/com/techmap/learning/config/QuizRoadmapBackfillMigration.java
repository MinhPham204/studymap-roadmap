package com.techmap.learning.config;

import com.techmap.learning.entity.Quiz;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class QuizRoadmapBackfillMigration {

  private final QuizRepository quizRepository;
  private final RoadMapRepository roadMapRepository;

  @EventListener(ApplicationReadyEvent.class)
  public void backfillQuizRoadmapIds() {
    List<Quiz> quizzesToBackfill = quizRepository.findAll().stream()
        .filter(quiz -> !Boolean.TRUE.equals(quiz.getDeleted()))
        .filter(quiz -> quiz.getNodeId() != null && !quiz.getNodeId().isBlank())
        .filter(quiz -> quiz.getRoadmapId() == null || quiz.getRoadmapId().isBlank())
        .toList();

    if (quizzesToBackfill.isEmpty()) {
      return;
    }

    List<RoadMap> activeRoadmaps = roadMapRepository.findAll().stream()
        .filter(roadMap -> !Boolean.TRUE.equals(roadMap.getIsDeleted()))
        .toList();

    Map<String, List<String>> roadmapIdsByNodeId = activeRoadmaps.stream()
        .flatMap(roadMap -> roadMap.getNodes().stream()
            .filter(Objects::nonNull)
            .map(Node::getNodeId)
            .filter(Objects::nonNull)
            .filter(nodeId -> !nodeId.isBlank())
            .map(nodeId -> Map.entry(nodeId, roadMap.getId())))
        .collect(Collectors.groupingBy(Map.Entry::getKey,
            Collectors.mapping(Map.Entry::getValue, Collectors.toList())));

    int migratedCount = 0;
    for (Quiz quiz : quizzesToBackfill) {
      List<String> roadmapIds = roadmapIdsByNodeId.getOrDefault(quiz.getNodeId(), List.of()).stream()
          .distinct()
          .toList();

      if (roadmapIds.size() == 1) {
        quiz.setRoadmapId(roadmapIds.getFirst());
        quizRepository.save(quiz);
        migratedCount++;
        continue;
      }

      if (roadmapIds.isEmpty()) {
        log.warn("Quiz roadmap backfill skipped for quiz {} because node {} was not found",
            quiz.getId(), quiz.getNodeId());
      } else {
        log.warn("Quiz roadmap backfill skipped for quiz {} because node {} matched multiple roadmaps {}",
            quiz.getId(), quiz.getNodeId(), roadmapIds);
      }
    }

    if (migratedCount > 0) {
      log.info("Quiz roadmap backfill updated {} quiz record(s)", migratedCount);
    }
  }
}
