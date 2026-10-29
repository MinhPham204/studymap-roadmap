package com.techmap.roadmap.entity;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/** Compact idempotency/audit/outbox record; intentionally contains no roadmap graph. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document("RoadmapPublishEvent")
@CompoundIndex(name = "idx_roadmap_publish_request", def = "{'roadmapId': 1, 'publishRequestId': 1}", unique = true)
public class RoadmapPublishEvent {
    @Id String id;
    String roadmapId;
    String migrationId;
    String publishRequestId;
    String actorId;
    String checkpointId;
    long checkpointSequence;
    Instant createdAt;
    String deliveryStatus;
    String eventType;
    String previousPublishEventId;
    String publishedEventId;
    String basePublishEventId;
    List<String> affectedAllocationIds;
    List<Change> changes;

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Change {
        String type;
        String logicalId;
        String allocationId;
        String titleBefore;
        String titleAfter;
        String assetIdBefore;
        String assetIdAfter;
    }
}
