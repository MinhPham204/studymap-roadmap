package com.techmap.roadmap.event;

import lombok.Builder;
import lombok.Data;

/**
 * Represents a document update event consumed from the Redis Stream.
 * Contains the full snapshot of nodes, edges, and roadmapInfo as JSON strings.
 */
@Data
@Builder
public class RoadmapStreamEvent {
    private String streamId; // trusted Redis entry id, supplied by consumer
    private String eventType;
    private String roadmapId;
    private String nodes; // JSON array of all nodes
    private String edges; // JSON array of all edges
    private String roadmapInfo; // JSON object { name, description, category: { id, name, description } }
    private String timestamp; // ISO 8601
    private String checkpointId;
    private String checkpointSequence;
    private String stateVector;
    private String publishRequestId;
}
