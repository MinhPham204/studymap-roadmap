package com.techmap.roadmap.audit;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

@Document(collection = "AdminAuditOutbox")
@CompoundIndex(name = "admin_audit_outbox_status_retry", def = "{'status':1,'nextAttemptAt':1}")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdminAuditOutboxDocument {
    @Id
    private String eventId;
    private String routingKey;
    private Map<String, Object> payload;
    @Indexed
    private String status;
    private int attemptCount;
    private Instant nextAttemptAt;
    private Instant createdAt;
}
