package com.techmap.roadmap.embedding;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** Small pointer to a committed CURRENT snapshot; never includes lesson text or credentials. */
@Document(collection = "EmbeddingSourceOutbox")
public record EmbeddingOutboxEvent(@Id String eventId, int schemaVersion, String sourceKind,
        String roadmapId, long roadmapRevision, String operation, Instant createdAt, String status) {
    public static EmbeddingOutboxEvent pending(String roadmapId, Long revision, Instant createdAt) {
        if (roadmapId == null || roadmapId.isBlank() || revision == null || revision < 0) {
            throw new IllegalArgumentException("A persisted roadmap ID and nonnegative revision are required");
        }
        return new EmbeddingOutboxEvent(UUID.randomUUID().toString(), 2, "CURRENT", roadmapId,
                revision, "RECONCILE", Objects.requireNonNull(createdAt), "PENDING");
    }
}
