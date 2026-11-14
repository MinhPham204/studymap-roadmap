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
        write(eventId, actor, "ROADMAP_CATEGORY", targetId, action, before, after, outcome, errorCode);
    }

    /** Same event for a target that is not a roadmap category (for example a community post). */
    public void writeTarget(String eventId, String actor, String targetType, String targetId, String action,
                            Map<String, Object> before, Map<String, Object> after) {
        write(eventId, actor, targetType, targetId, action, before, after, "SUCCESS", null);
    }

    private void write(String eventId, String actor, String targetType, String targetId, String action,
                       Map<String, Object> before, Map<String, Object> after, String outcome, String errorCode) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId); payload.put("source", "ROADMAP"); payload.put("actorId", actor);
        payload.put("correlationId", eventId);
        payload.put("targetType", targetType); payload.put("targetId", targetId);
        payload.put("action", action); payload.put("before", before); payload.put("after", after);
        payload.put("outcome", outcome); payload.put("occurredAt", Instant.now().toString());
        if (errorCode != null) payload.put("errorCode", errorCode);
        repository.save(AdminAuditOutboxDocument.builder().eventId(eventId).routingKey("admin.audit.roadmap")
                .payload(payload).status("PENDING").attemptCount(0).nextAttemptAt(Instant.now())
                .createdAt(Instant.now()).build());
    }
}
