package com.techmap.roadmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.embedding.EmbeddingSourceOutbox;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.event.RoadmapStreamEvent;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import com.techmap.roadmap.service.impl.RoadmapDocumentSyncService;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RoadmapRealtimeOutboxTest {
    @Test void enabledConsumerUsesOutboxBoundaryAndPostimage() {
        var mongo = mock(MongoTemplate.class);
        var outbox = mock(EmbeddingSourceOutbox.class);
        when(outbox.isEnabled()).thenReturn(true);
        when(outbox.writeIfPresent(any())).thenAnswer(call -> ((Supplier<?>) call.getArgument(0)).get());
        when(mongo.exists(any(Query.class), eq(RoadMap.class))).thenReturn(true);
        var saved = RoadMap.builder().sourceRevision(4L).build();
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(RoadMap.class))).thenReturn(saved);
        var service = new RoadmapDocumentSyncService(mongo, new ObjectMapper(), mock(RoadmapCategoryRepository.class), outbox);
        assertThat(service.applySnapshot(RoadmapStreamEvent.builder().roadmapId("r").streamId("100-1").nodes("[]").edges("[]").build())).isTrue();
        verify(outbox).writeIfPresent(any());
        verify(mongo).findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(RoadMap.class));
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(RoadMap.class));
    }

    @Test void transactionFailurePropagatesForRedisRedelivery() {
        var mongo = mock(MongoTemplate.class);
        var outbox = mock(EmbeddingSourceOutbox.class);
        when(outbox.isEnabled()).thenReturn(true);
        when(mongo.exists(any(Query.class), eq(RoadMap.class))).thenReturn(true);
        when(outbox.writeIfPresent(any())).thenThrow(new IllegalStateException("outbox unavailable"));
        var service = new RoadmapDocumentSyncService(mongo, new ObjectMapper(), mock(RoadmapCategoryRepository.class), outbox);
        assertThatThrownBy(() -> service.applySnapshot(RoadmapStreamEvent.builder().roadmapId("r").streamId("100-1").nodes("[]").edges("[]").build()))
                .isInstanceOf(IllegalStateException.class);
    }
}
