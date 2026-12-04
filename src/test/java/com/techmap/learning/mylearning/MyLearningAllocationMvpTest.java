package com.techmap.learning.mylearning;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapResponse;
import com.techmap.roadmap.repository.impl.RoadmapNoteRepository;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

class MyLearningAllocationMvpTest {
    private final MyLearningAccess access = mock(MyLearningAccess.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final MyLearningService service = new MyLearningService(access, mongo,
            mock(MyLearningItemRepository.class), mock(RoadmapNoteRepository.class));

    @Test void markerIdentitySeparatesPersonalAndTwoAllocations() {
        service.startRoadmap("user", "roadmap", null);
        service.startRoadmap("user", "roadmap", "a");
        service.startRoadmap("user", "roadmap", "b");
        service.startRoadmap("user", "roadmap", "a");
        var queries = ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(4)).upsert(queries.capture(), any(Update.class), eq("PersonalLearningRoadmap"));
        var ids = queries.getAllValues().stream().map(q -> q.getQueryObject().getString("_id")).toList();
        assertNotEquals(ids.get(0), ids.get(1));
        assertNotEquals(ids.get(1), ids.get(2));
        assertEquals(ids.get(1), ids.get(3));
        verify(access, times(2)).load("user", "roadmap", "a");
    }

    @Test void deniedAllocationCannotWriteMarker() {
        when(access.load("user", "roadmap", "other")).thenThrow(new AppException(ErrorCode.FORBIDDEN));
        assertThrows(AppException.class, () -> service.startRoadmap("user", "roadmap", "other"));
        verifyNoInteractions(mongo);
    }

    @Test void assignedAndStartedAreScopedToAllocation() {
        var a = RoadmapResponse.builder().id("roadmap").classId("class-a").className("Class A").allocationId("a").build();
        var b = RoadmapResponse.builder().id("roadmap").classId("class-b").className("Class B").allocationId("b").build();
        when(access.classRoadmaps("user")).thenReturn(List.of(a, b));
        var published = RoadmapPublishedResponse.builder().name("Published").build();
        when(access.load("user", "roadmap", "a")).thenReturn(new MyLearningAccess.Source(published, "class-a"));
        when(access.load("user", "roadmap", "b")).thenReturn(new MyLearningAccess.Source(published, "class-b"));
        when(mongo.exists(any(Query.class), eq("PersonalLearningRoadmap"))).thenReturn(false, true);
        var results = service.classLearningRoadmaps("user");
        assertEquals(2, results.size());
        assertFalse(results.get(0).started());
        assertTrue(results.get(1).started());
        assertEquals("class-b", results.get(1).classId());
        assertEquals("b", results.get(1).allocationId());
    }
}
