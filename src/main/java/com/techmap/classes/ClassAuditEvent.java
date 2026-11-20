package com.techmap.classes;

import java.time.Instant;
import java.util.List;

/** Metadata only. Stored in the same atomic document write as the mutation. */
public record ClassAuditEvent(String eventId, String classId, String actorId, String action,
                             String targetId, Instant occurredAt, long revision, List<String> changedFields) {
    static ClassAuditEvent of(String classId, String actor, String action, String target, long revision, List<String> fields) {
        return new ClassAuditEvent(target + ":audit:" + revision, classId, actor, action, target, Instant.now(), revision, fields);
    }
}
