package com.techmap.classes;

import com.techmap.roadmap.entity.RoadmapPublishEvent;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ClassRoadmapChangeServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    private final ClassRoadmapChangeService service = new ClassRoadmapChangeService(mongo, allocations);

    @Test
    void returnsOnlySafeChangeSummaryWithinAuthorizedAllocationContext() {
        var allocation = ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1")
                .roadmapId("roadmap-1").build();
        when(allocations.requireLearnerAllocation("allocation-1", "student-1")).thenReturn(allocation);
        var event = RoadmapPublishEvent.builder().id("event-1").roadmapId("roadmap-1")
                .publishedEventId("publish-1").createdAt(Instant.parse("2026-10-29T00:00:00Z"))
                .deliveryStatus("SENT").affectedAllocationIds(List.of("allocation-1"))
                .changes(List.of(RoadmapPublishEvent.Change.builder().type("ACTIVITY_UPDATED")
                        .titleBefore("Old quiz").titleAfter("New quiz").assetIdBefore("secret-old")
                        .assetIdAfter("secret-new").build())).build();
        when(mongo.find(any(Query.class), eq(RoadmapPublishEvent.class))).thenReturn(List.of(event));

        var history = service.forLearner("class-1", "allocation-1", "student-1");

        assertThat(history).hasSize(1);
        assertThat(history.get(0).changes()).containsExactly(
                new ClassRoadmapChangeService.ChangeItem("ACTIVITY_UPDATED", "Old quiz", "New quiz"));
        verify(mongo).find(any(Query.class), eq(RoadmapPublishEvent.class));
    }
}
