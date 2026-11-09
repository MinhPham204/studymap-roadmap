package com.techmap.roadmap.entity;

import java.time.Instant;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@Document("ResourceStudySession")
@CompoundIndexes({
    @CompoundIndex(name = "resource_session_state", def = "{'stateId':1,'openedAt':-1}"),
    @CompoundIndex(name = "resource_session_open_event", def = "{'userId':1,'openEventId':1}", unique = true)
})
public class ResourceStudySession {
    @Id private String id;
    private String stateId;
    private String userId;
    private String openEventId;
    private Instant openedAt;
    private Instant closedAt;
    private Instant lastHeartbeatAt;
    private Instant lastInteractionAt;
    private String lastReadPosition;
    private Integer totalPages;
    private long activeStudyMillis;
    private Long lastVideoPositionMillis;
    private Long lastVideoSequence;
}
