package com.techmap.learning.community;

import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

/** One user's report of a post or reply. Unique per (target_type, target_id, reporter_id). */
@Getter
@Setter
@Document("CommunityReport")
public class CommunityReport {
    @Id
    private String id;
    @Field("target_type")
    private CommunityTargetType targetType;
    @Field("target_id")
    private String targetId;
    @Field("post_id")
    private String postId;
    @Field("reporter_id")
    private String reporterId;
    @Field("reason")
    private CommunityReportReason reason;
    @Field("note")
    private String note;
    @Field("status")
    private CommunityReportStatus status;
    @Field("created_at")
    private LocalDateTime createdAt;
    @Field("resolved_by")
    private String resolvedBy;
    @Field("resolved_at")
    private LocalDateTime resolvedAt;
    @Field("resolution_note")
    private String resolutionNote;
}
