package com.techmap.roadmap.entity;

import java.time.Instant;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@Document("ResourceStudyEvent")
@CompoundIndex(name = "resource_event_state", def = "{'stateId':1,'receivedAt':1}")
public class ResourceStudyEvent {
    @Id private String id;
    private String sessionId;
    private String stateId;
    private String userId;
    private String kind;
    private Instant receivedAt;
    private long creditedMillis;
    private Instant activeStartAt;
    private Instant activeEndAt;
    private Long videoStartMillis;
    private Long videoEndMillis;
}
