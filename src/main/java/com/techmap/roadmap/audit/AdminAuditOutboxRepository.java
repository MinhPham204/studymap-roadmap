package com.techmap.roadmap.audit;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;

public interface AdminAuditOutboxRepository extends MongoRepository<AdminAuditOutboxDocument, String> {
    List<AdminAuditOutboxDocument> findTop100ByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            String status, Instant now);
}
