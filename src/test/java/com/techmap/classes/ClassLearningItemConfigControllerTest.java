package com.techmap.classes;

import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.shared.exception.AppException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClassLearningItemConfigControllerTest {
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    final ClassLearningItemConfigController controller = new ClassLearningItemConfigController(mongo, allocations);

    @Test void foreignClassAndResourceAreRejectedBeforeWriting() {
        var allocation = ClassRoadmapAllocation.builder().id("a").classId("class-a").roadmapId("roadmap").build();
        when(allocations.requireTeacherAllocation("a", "teacher")).thenReturn(allocation);
        when(mongo.findById("roadmap", RoadmapPublishedCurrent.class)).thenReturn(RoadmapPublishedCurrent.builder()
                .nodes(List.of(Node.builder().nodeId("node").resources(List.of(ResourceNode.builder().resourceId("resource-a").build())).build())).build());
        {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher", "x"));
            var request = new ClassLearningItemConfigController.Request("PUBLISHED_RESOURCE", "node", "resource-a", null, false);
            assertThatThrownBy(() -> controller.put("class-b", "a", request)).isInstanceOf(AppException.class);
            var foreign = new ClassLearningItemConfigController.Request("PUBLISHED_RESOURCE", "node", "resource-b", null, false);
            assertThatThrownBy(() -> controller.put("class-a", "a", foreign)).isInstanceOf(AppException.class);
            verify(mongo, never()).save(any(ClassLearningItemConfig.class));
        }
    }

    @Test void clearingDeadlineRetainsRequirementAndClearingBothRemovesOnlyMatchingIdentity() {
        var allocation = ClassRoadmapAllocation.builder().id("a").classId("class-a").roadmapId("roadmap").build();
        when(allocations.requireTeacherAllocation("a", "teacher")).thenReturn(allocation);
        when(mongo.findById("roadmap", RoadmapPublishedCurrent.class)).thenReturn(RoadmapPublishedCurrent.builder()
                .nodes(List.of(Node.builder().nodeId("node").content("lesson").build())).build());
        {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("teacher", "x"));
            controller.put("class-a", "a", new ClassLearningItemConfigController.Request("CONTENT", "node", null, Instant.parse("2030-01-01T00:00:00Z"), true));
            controller.put("class-a", "a", new ClassLearningItemConfigController.Request("CONTENT", "node", null, null, true));
            var configs = org.mockito.ArgumentCaptor.forClass(ClassLearningItemConfig.class);
            verify(mongo, times(2)).save(configs.capture());
            assertThat(configs.getAllValues().get(0).id()).isEqualTo(configs.getAllValues().get(1).id());
            assertThat(configs.getValue().deadlineAt()).isNull();
            assertThat(configs.getValue().required()).isTrue();
            controller.put("class-a", "a", new ClassLearningItemConfigController.Request("CONTENT", "node", null, null, null));
            var query = org.mockito.ArgumentCaptor.forClass(Query.class);
            verify(mongo).remove(query.capture(), eq(ClassLearningItemConfig.class));
            assertThat(query.getValue().getQueryObject().get("_id")).isEqualTo(configs.getValue().id());
        }
    }

    @Test void studentReadDelegatesAllocationAuthorization() {
        {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("student", "x"));
            controller.list("class-a", "a");
            verify(allocations).getPublished("class-a", "a", "student");
            var query = org.mockito.ArgumentCaptor.forClass(Query.class);
            verify(mongo).find(query.capture(), eq(ClassLearningItemConfig.class));
            assertThat(query.getValue().getQueryObject().get("allocationId")).isEqualTo("a");
        }
    }
}
