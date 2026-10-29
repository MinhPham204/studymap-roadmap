package com.techmap.roadmap.entity;

import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/** The single learner-facing Published snapshot for a roadmap. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document("RoadmapPublishedCurrent")
public class RoadmapPublishedCurrent {
    @Id String roadmapId;
    String migrationId;
    String publishEventId;
    String publishRequestId;
    String checkpointId;
    long checkpointSequence;
    String name;
    String description;
    List<Node> nodes;
    List<Edge> edges;
    List<RoadmapActivityAttachment> attachments;
    RoadmapCategoryResponse category;
    String publishedBy;
    Instant publishedAt;
    String lastPublishRequestKey;
    String lastPublishDeliveryStatus;
    List<RoadmapPublishEvent.Change> lastPublishChanges;
    List<PlacementResolution> placementResolutions;
    /** Compact outbox entries are embedded so Published content and event commit atomically. */
    List<OutboxEntry> outboxEntries;

    @Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
    public static class PlacementResolution {
        String placementId;
        String allocationId;
        String action;
        String targetNodeId;
        String publishEventId;
    }

    @Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
    public static class OutboxEntry {
        String id;
        String roadmapId;
    String migrationId;
        String publishRequestId;
        String actorId;
        String eventType;
        String previousPublishEventId;
        String publishedEventId;
        String basePublishEventId;
        List<String> affectedAllocationIds;
        String checkpointId;
        long checkpointSequence;
        Instant createdAt;
        String deliveryStatus;
        List<RoadmapPublishEvent.Change> changes;
    }
}
