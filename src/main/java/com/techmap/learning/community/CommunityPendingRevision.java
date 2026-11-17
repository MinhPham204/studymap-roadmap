package com.techmap.learning.community;

import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Field;

/** At most one revision of an approved post waiting for (or rejected by) an admin. */
@Getter
@Setter
public class CommunityPendingRevision {
    @Field("title")
    private String title;
    @Field("body")
    private String body;
    @Field("body_format")
    private CommunityBodyFormat bodyFormat;
    @Field("source_roadmap_id")
    private String sourceRoadmapId;
    /** Full proposed clip state (null = no clip); only applied on approval when {@code videoChanged}. */
    @Field("video")
    private CommunityVideo video;
    @Field("video_changed")
    private Boolean videoChanged;
    @Field("media_file_ids")
    private java.util.List<String> mediaFileIds;
    @Field("submitted_at")
    private LocalDateTime submittedAt;
    @Field("status")
    private CommunityModerationStatus status;
    @Field("rejection_reason")
    private String rejectionReason;
    @Field("reviewed_by")
    private String reviewedBy;
    @Field("reviewed_at")
    private LocalDateTime reviewedAt;
}
