package com.techmap.roadmap.entity;

import com.techmap.roadmap.dto.response.roadmap.CreateRoadMapResponse;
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

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document(collection = "RoadmapDuplicateRequest")
public class RoadmapDuplicateRequest {
    @Id
    String id;
    String status;
    String sourceRoadmapId;
    String actorId;
    String requestedName;
    String requestedSource;
    String requestedCheckpointId;
    Long requestedCheckpointSequence;
    String destinationRoadmapId;
    CreateRoadMapResponse response;
    Instant createdAt;
    Instant completedAt;
}
