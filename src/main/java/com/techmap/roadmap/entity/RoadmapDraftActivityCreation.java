package com.techmap.roadmap.entity;

import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document(collection = "RoadmapDraftActivityCreation")
public class RoadmapDraftActivityCreation {
    @Id String id;
    String roadmapId;
    String actorId;
    String requestId;
    String fingerprint;
    String assetType;
    String assetId;
    String title;
    Instant createdAt;
}
