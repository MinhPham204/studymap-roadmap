package com.techmap.roadmap;

import com.techmap.roadmap.embedding.EmbeddingOutboxEvent;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmbeddingOutboxEventTest {
    @Test void pointerContainsCommittedIdentityAndNoLessonText() {
        var now = Instant.parse("2026-01-01T00:00:00Z");
        var event = EmbeddingOutboxEvent.pending("roadmap-1", 3L, now);
        assertThat(event.schemaVersion()).isEqualTo(2);
        assertThat(event.sourceKind()).isEqualTo("CURRENT");
        assertThat(event.roadmapId()).isEqualTo("roadmap-1");
        assertThat(event.roadmapRevision()).isEqualTo(3);
        assertThat(event.operation()).isEqualTo("RECONCILE");
        assertThat(event.status()).isEqualTo("PENDING");
        assertThat(event.eventId()).isNotBlank();
        assertThat(event.createdAt()).isEqualTo(now);
    }

    @Test void refusesUncommittedOrInvalidIdentity() {
        assertThatThrownBy(() -> EmbeddingOutboxEvent.pending("", 1L, Instant.now())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EmbeddingOutboxEvent.pending("r", null, Instant.now())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EmbeddingOutboxEvent.pending("r", -1L, Instant.now())).isInstanceOf(IllegalArgumentException.class);
    }
}
