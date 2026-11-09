package com.techmap.roadmap.audit;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class AdminAuditOutboxWriter {
    private final AdminAuditOutboxRepository repository;

    public void write(String eventId, String actor, String targetId, String action,
                      Map<String, Object> before, Map<String, Object> after) {
        write(eventId, actor, targetId, action, before, after, "SUCCESS", null);
    }

    public void write(String eventId, String actor, String targetId, String action,
                      Map<String, Object> before, Map<String, Object> after, String outcome, String errorCode) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId); payload.put("source", "ROADMAP"); payload.put("actorId", actor);
        payload.put("correlationId", eventId);
        payload.put("targetType", "ROADMAP_CATEGORY"); payload.put("targetId", targetId);
        payload.put("action", action); payload.put("before", before); payload.put("after", after);
        payload.put("outcome", outcome); payload.put("occurredAt", Instant.now().toString());
        if (errorCode != null) payload.put("errorCode", errorCode);
        repository.save(AdminAuditOutboxDocument.builder().eventId(eventId).routingKey("admin.audit.roadmap")
                .payload(payload).status("PENDING").attemptCount(0).nextAttemptAt(Instant.now())
                .createdAt(Instant.now()).build());
    }
}
