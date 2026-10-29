package com.techmap.classes;

import com.techmap.roadmap.entity.Node;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StudyPlanServiceTest {
    @Test void ownerCanAssignRoadmapLevelQuizAndFlashcardsToARealNode() {
        for (String kind : List.of("QUIZ", "FLASHCARD")) {
            assertThat(save(kind, null, "n1").getActivities().getFirst().nodeId()).isEqualTo("n1");
            assertThatThrownBy(() -> save(kind, null, "foreign-node")).isInstanceOf(AppException.class);
            assertThatThrownBy(() -> save(kind, null, null)).isInstanceOf(AppException.class);
        }
    }

    @Test void contentPinnedToSnapshotNodeCannotBeReassigned() {
        assertThatThrownBy(() -> save("QUIZ", "n1", "n2")).isInstanceOf(AppException.class);
    }

    private StudyPlan save(String kind, String sourceNode, String selectedNode) {
        var mongo = mock(MongoTemplate.class);
        var allocations = mock(ClassAllocationService.class);
        var versions = mock(PublishedVersionService.class);
        var classes = mock(ClassService.class);
        var classroom = new ClassDtos.ClassResponse("class", "Class", null, "teacher", true, 0,
                null, null, null, List.of());
        when(classes.detail("class", "teacher")).thenReturn(classroom);
        var allocation = new ClassAllocation();
        allocation.setId("allocation"); allocation.setClassId("class"); allocation.setVersionId("version");
        allocation.setVersionContents(Map.of("version", List.of(kind + ":content")));
        when(allocations.access("class", "allocation", "teacher", false)).thenReturn(allocation);
        var version = new PublishedVersion();
        version.setNodes(List.of(Node.builder().nodeId("n1").build(), Node.builder().nodeId("n2").build()));
        when(versions.require("version")).thenReturn(version);
        when(versions.contents(version)).thenReturn(List.of(new AllocationDtos.Content(kind, "content", sourceNode, "Content")));
        when(mongo.save(any(StudyPlan.class))).thenAnswer(call -> call.getArgument(0));
        var request = new StudyPlan.SaveRequest(List.of(new StudyPlan.Activity(kind + ":content", kind,
                selectedNode, "Content", null, true, 0, List.of())), null);
        return new StudyPlanService(mongo, allocations, versions, classes).save("class", "allocation", "version", request, "teacher");
    }
}
