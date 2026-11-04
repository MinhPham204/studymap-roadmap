package com.techmap.roadmap;

import com.techmap.roadmap.embedding.EmbeddingSourceOutbox;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.repository.impl.RoadMapRevisionWriterImpl;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RoadMapRevisionWriterOutboxTest {
    @Test void writerUsesOutboxBoundaryForNewRoadmap() {
        var mongo = mock(MongoTemplate.class);
        var outbox = mock(EmbeddingSourceOutbox.class);
        var roadmap = RoadMap.builder().ownerId("teacher").build();
        when(outbox.write(any())).thenAnswer(call -> ((Supplier<?>) call.getArgument(0)).get());
        when(mongo.insert(roadmap)).thenAnswer(call -> {
            roadmap.setId("new-roadmap");
            return roadmap;
        });
        var result = new RoadMapRevisionWriterImpl(mongo, outbox).save(roadmap);
        assertThat(result.getSourceRevision()).isZero();
        assertThat(result.getId()).isEqualTo("new-roadmap");
        verify(outbox).write(any());
        verify(mongo).insert(roadmap);
    }

    @Test void failureRestoresNewEntityIdentityForSafeRetry() {
        var mongo = mock(MongoTemplate.class);
        var outbox = mock(EmbeddingSourceOutbox.class);
        var roadmap = RoadMap.builder().ownerId("teacher").build();
        when(mongo.insert(roadmap)).thenAnswer(call -> { roadmap.setId("generated"); return roadmap; });
        when(outbox.write(any())).thenAnswer(call -> {
            ((Supplier<?>) call.getArgument(0)).get();
            throw new IllegalStateException("outbox failed");
        });
        assertThatThrownBy(() -> new RoadMapRevisionWriterImpl(mongo, outbox).save(roadmap))
                .isInstanceOf(IllegalStateException.class);
        assertThat(roadmap.getId()).isNull();
        assertThat(roadmap.getSourceRevision()).isNull();
    }
}
