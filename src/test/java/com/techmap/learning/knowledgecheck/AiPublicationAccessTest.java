package com.techmap.learning.knowledgecheck;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.techmap.learning.entity.Quiz;
import com.techmap.learning.exception.AppException;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AiPublicationAccessTest {
    private final RoadMapRepository roadmaps = mock(RoadMapRepository.class);
    private final AiPublicationAccess access = new AiPublicationAccess(roadmaps);

    @Test
    void studentCanOpenPublishedAiQuizFromPublicRoadmapWithoutAllocation() {
        Quiz quiz = Quiz.builder().roadmapId("roadmap").knowledgeCheckPublicationId("publication").build();
        RoadMap roadmap = RoadMap.builder().ownerId("teacher").scope(EAccessStatusRoadmap.PUBLIC).build();
        when(roadmaps.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(roadmap));

        access.check(quiz, "student");
    }

    @Test
    void privateRoadmapStillRequiresOwnerOrExplicitPermission() {
        Quiz quiz = Quiz.builder().roadmapId("roadmap").knowledgeCheckPublicationId("publication").build();
        RoadMap roadmap = RoadMap.builder().ownerId("teacher").scope(EAccessStatusRoadmap.ALL).build();
        when(roadmaps.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(roadmap));

        assertThatThrownBy(() -> access.check(quiz, "student")).isInstanceOf(AppException.class);
    }
}
