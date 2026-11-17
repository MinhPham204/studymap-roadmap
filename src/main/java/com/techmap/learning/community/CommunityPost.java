package com.techmap.learning.community;

import com.techmap.learning.entity.BaseModel;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Getter
@Setter
@Document("CommunityPost")
public class CommunityPost extends BaseModel {
    @Field("topic_id")
    private String topicId;
    @Field("author_id")
    private String authorId;
    @Field("author_name")
    private String authorName;
    @Field("post_type")
    private CommunityPostType postType;
    @Field("title")
    private String title;
    @Field("body")
    private String body;
    @Field("body_format")
    private CommunityBodyFormat bodyFormat;
    @Field("source_roadmap_id")
    private String sourceRoadmapId;
    @Field("reply_count")
    private long replyCount;
    @Field("moderation_status")
    private CommunityModerationStatus moderationStatus;
    @Field("submitted_at")
    private LocalDateTime submittedAt;
    @Field("reviewed_by")
    private String reviewedBy;
    @Field("reviewed_at")
    private LocalDateTime reviewedAt;
    @Field("rejection_reason")
    private String rejectionReason;
    @Field("pending_revision")
    private CommunityPendingRevision pendingRevision;
    @Field("like_count")
    private long likeCount;
    @Field("accepted_reply_id")
    private String acceptedReplyId;
    @Field("author_role")
    private CommunityAuthorRole authorRole;
    @Field("hidden")
    private Boolean hidden;
    @Field("hidden_at")
    private LocalDateTime hiddenAt;
    @Field("hidden_by")
    private String hiddenBy;
    /** Normalised title + body text for search; absent on posts created before search existed. */
    @Field("search_text")
    private String searchText;
    /** Optional clip (at most one); changed through a pending revision once the post is approved. */
    @Field("video")
    private CommunityVideo video;
    /** Storage file ids referenced by the body (images) and, for posts, the clip; absent on older documents. */
    @Field("media_file_ids")
    private java.util.List<String> mediaFileIds;

    /** Documents created before the review flow have no status and count as approved. */
    public boolean approved() { return moderationStatus == null || moderationStatus == CommunityModerationStatus.APPROVED; }
    public boolean hiddenByModerator() { return Boolean.TRUE.equals(hidden); }
}
