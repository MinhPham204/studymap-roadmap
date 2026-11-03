package com.techmap.roadmap.event;

import com.techmap.roadmap.service.impl.RoadmapDocumentSyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Processes roadmap document update events from Redis Stream.
 * <p>
 * Deserializes the MapRecord fields into a {@link RoadmapStreamEvent} and
 * delegates
 * to {@link RoadmapDocumentSyncService} for MongoDB persistence.
 * <p>
 * Edge case handling:
 * <ul>
 * <li>Unknown eventType → log warning, return normally (message will be
 * ACKed)</li>
 * <li>Missing roadmap → sync service returns false, log warning, return
 * normally (ACKed)</li>
 * <li>MongoDB write failure → exception propagates, message stays in PEL for
 * re-delivery</li>
 * </ul>
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class RoadmapStreamProcessor {

    private static final String EVENT_TYPE_DOCUMENT_UPDATED = "DOCUMENT_UPDATED";
    private static final String EVENT_TYPE_DRAFT_CHECKPOINT = "DRAFT_CHECKPOINT";

    private final RoadmapDocumentSyncService syncService;

    /**
     * Process a single message from the Redis Stream.
     *
     * @param eventData the raw Map&lt;String, String&gt; from the MapRecord
     * @throws RuntimeException if MongoDB write fails (message will NOT be ACKed)
     */
    public RoadmapStreamEvent processEvent(Map<String, String> eventData) {
        // 1. Deserialize fields
        RoadmapStreamEvent event = RoadmapStreamEvent.builder()
                .streamId(eventData.get("_streamId"))
                .eventType(eventData.get("eventType"))
                .roadmapId(eventData.get("roadmapId"))
                .nodes(eventData.get("nodes"))
                .edges(eventData.get("edges"))
                .roadmapInfo(eventData.get("roadmapInfo"))
                .timestamp(eventData.get("timestamp"))
                .checkpointId(eventData.get("checkpointId"))
                .checkpointSequence(eventData.get("checkpointSequence"))
                .stateVector(eventData.get("stateVector"))
                .publishRequestId(eventData.get("publishRequestId"))
                .build();

        String eventType = event.getEventType();
        String roadmapId = event.getRoadmapId();

        log.info("Processing stream event: type={}, roadmapId={}, timestamp={}",
                eventType, roadmapId, event.getTimestamp());

        // 2. Validate required fields
        if (roadmapId == null || roadmapId.isBlank()) {
            log.warn("Received stream event with missing roadmapId — skipping");
            return null; // ACK (discard malformed message)
        }

        if (EVENT_TYPE_DRAFT_CHECKPOINT.equals(eventType)) {
            syncService.applyDraftSnapshot(event);
            return event;
        }

        // 3. Route by event type
        if (!EVENT_TYPE_DOCUMENT_UPDATED.equals(eventType)) {
            log.warn("Unknown eventType '{}' for roadmap {} — skipping", eventType, roadmapId);
            return null; // ACK (unknown event types are ignored)
        }

        // 4. Delegate to sync service — may throw on MongoDB failure
        boolean updated = syncService.applySnapshot(event);

        if (!updated) {
            log.warn("Roadmap {} not found or deleted — event discarded", roadmapId);
            // Return normally so the legacy event is ACKed (no point retrying a missing roadmap)
        }
        return null;
    }
}
