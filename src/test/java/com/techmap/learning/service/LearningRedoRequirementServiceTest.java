package com.techmap.learning.service;

import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.dto.request.RequestRedoRequest;
import com.techmap.learning.entity.LearningRedoRequirement;
import com.techmap.learning.entity.Quiz;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LearningRedoRequirementServiceTest {
    @Mock MongoTemplate mongo;
    @Mock ClassRoadmapAllocationService allocations;
    @InjectMocks LearningRedoRequirementService service;

    @Test
    void createsAllocationScopedRequirementWithActorAndReasonAndIsIdempotent() {
        var allocation = ClassRoadmapAllocation.builder().id("alloc-1").classId("class-1").roadmapId("roadmap-1").build();
        when(allocations.requireTeacherAllocation("alloc-1", "teacher-1")).thenReturn(allocation);
        when(mongo.findById("roadmap-1", RoadmapPublishedCurrent.class)).thenReturn(
                RoadmapPublishedCurrent.builder().publishEventId("event-2").attachments(List.of(
                        RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                                .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-2").build()))
                        .lastPublishChanges(List.of(com.techmap.roadmap.entity.RoadmapPublishEvent.Change.builder()
                                .type("ACTIVITY_UPDATED").logicalId("activity-1").build())).build());
        when(mongo.findById("quiz-2", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(allocations.requireLearnerAllocation("alloc-1", "student-1")).thenReturn(allocation);
        when(mongo.findOne(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(null);
        when(mongo.findOne(any(Query.class), eq(LearningRedoRequirement.class))).thenReturn(null);
        when(mongo.insert(any(LearningRedoRequirement.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.request("class-1", "alloc-1", new RequestRedoRequest("activity-1", "event-2",
                RoadmapActivityAttachment.AssetType.QUIZ, "quiz-2", List.of("student-1"), "Updated instructions"), "teacher-1");

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().allocationId()).isEqualTo("alloc-1");
        assertThat(result.getFirst().studentId()).isEqualTo("student-1");
        assertThat(result.getFirst().requestedBy()).isEqualTo("teacher-1");
        assertThat(result.getFirst().reason()).isEqualTo("Updated instructions");
        verify(allocations).requireLearnerAllocation("alloc-1", "student-1");
    }

    @Test
    void rejectsRedoForStaleOrUnattachedActivity() {
        when(allocations.requireTeacherAllocation("alloc-1", "teacher-1")).thenReturn(
                ClassRoadmapAllocation.builder().id("alloc-1").classId("class-1").roadmapId("roadmap-1").build());
        when(mongo.findById("quiz-2", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        when(mongo.findById("roadmap-1", RoadmapPublishedCurrent.class)).thenReturn(
                RoadmapPublishedCurrent.builder().publishEventId("event-3").attachments(List.of()).build());
        assertThatThrownBy(() -> service.request("class-1", "alloc-1", new RequestRedoRequest("activity-1", "event-2",
                RoadmapActivityAttachment.AssetType.QUIZ, "quiz-2", List.of("student-1"), "Changed"), "teacher-1"))
                .isInstanceOf(AppException.class);
    }
}
