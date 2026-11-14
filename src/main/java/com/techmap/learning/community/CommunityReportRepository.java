package com.techmap.learning.community;

import java.time.LocalDateTime;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface CommunityReportRepository extends MongoRepository<CommunityReport, String> {
    boolean existsByTargetTypeAndTargetIdAndReporterId(CommunityTargetType type, String targetId, String reporterId);
    long countByReporterIdAndCreatedAtAfter(String reporterId, LocalDateTime after);
    long countByTargetTypeAndTargetIdAndStatus(CommunityTargetType type, String targetId, CommunityReportStatus status);
}
