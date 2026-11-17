package com.techmap.learning.community;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDateTime;
import java.util.List;
import jakarta.validation.constraints.*;

public final class CommunityDtos {
    private CommunityDtos() {}
    public record TopicRequest(@NotBlank @Size(max=100) String name, @Size(max=500) String description) {}
    /** {@code videoFileId}: absent keeps the current clip, empty removes it, an id sets it. */
    public record PostRequest(@NotNull CommunityPostType postType, @NotBlank @Size(max=200) String title,
            @NotBlank @Size(max=100000) String body, String sourceRoadmapId, CommunityBodyFormat bodyFormat,
            @Size(max=64) String videoFileId) {
        public PostRequest(CommunityPostType type,String title,String body,String source) { this(type,title,body,source,null,null); }
        public PostRequest(CommunityPostType type,String title,String body,String source,CommunityBodyFormat format) { this(type,title,body,source,format,null); }
    }
    public record EditPostRequest(@NotBlank @Size(max=200) String title,
            @NotBlank @Size(max=100000) String body, String sourceRoadmapId, CommunityBodyFormat bodyFormat,
            @Size(max=64) String videoFileId) {
        public EditPostRequest(String title,String body,String source) { this(title,body,source,null,null); }
        public EditPostRequest(String title,String body,String source,CommunityBodyFormat format) { this(title,body,source,format,null); }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record VideoView(String fileId, String contentType, long size, long durationMillis) {
        static VideoView of(CommunityVideo video) {
            return video == null ? null : new VideoView(video.getFileId(), video.getContentType(), video.getSize(), video.getDurationMillis());
        }
    }
    /** Plain replies keep the 5000 character limit; HTML replies are limited on visible text after sanitizing. */
    public record ReplyRequest(@NotBlank @Size(max=50000) String body, CommunityBodyFormat bodyFormat, String quotedReplyId) {
        public ReplyRequest(String body) { this(body, null, null); }
    }
    public record AcceptedReplyRequest(@NotBlank String replyId) {}
    public record ReportRequest(@NotNull CommunityReportReason reason, @Size(max=500) String note) {}
    public record LikeView(long likeCount, boolean likedByMe) {}
    public record TopicView(String id, String name, String description) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SourceView(String roadmapId, String status, String name, String description) {}
    /** Quote of another reply in the same post; excerpt and author are null once the original is gone. */
    public record QuoteView(String replyId, String authorName, String excerpt, boolean available) {}
    /** Only the author (and admins) see this. */
    public record PendingRevisionView(String title, String body, CommunityBodyFormat bodyFormat, String sourceRoadmapId,
            LocalDateTime submittedAt, CommunityModerationStatus status, String rejectionReason, VideoView video,
            boolean videoChanged) {}
    public record PostView(String id, String topicId, CommunityPostType postType, String title, String body,
            String authorId, String authorName, long replyCount, LocalDateTime createdAt,
            LocalDateTime updatedAt, SourceView source, boolean mine, String topicName, CommunityBodyFormat bodyFormat,
            long likeCount, boolean likedByMe, CommunityAuthorRole authorRole, String acceptedReplyId, boolean solved,
            boolean hidden, CommunityModerationStatus moderationStatus, String rejectionReason,
            PendingRevisionView pendingRevision, ReplyView acceptedReply, VideoView video) {}
    public record ReplyView(String id, String postId, String authorId, String authorName, String body,
            LocalDateTime createdAt, LocalDateTime updatedAt, boolean mine, long likeCount, boolean likedByMe,
            CommunityAuthorRole authorRole, CommunityBodyFormat bodyFormat, QuoteView quote, boolean hidden) {}

    // ---- admin ----
    public record SearchReindexResult(long updated) {}
    public record ReviewRequest(@NotNull LocalDateTime submittedAt) {}
    public record RejectRequest(@NotNull LocalDateTime submittedAt, @NotBlank @Size(max=500) String reason) {}
    public record ResolveRequest(@NotNull ResolveAction action, @Size(max=500) String note) {}
    public enum ResolveAction { HIDE, KEEP }
    public enum SubmissionKind { NEW, REVISION }
    public record CurrentContent(String title, String body, CommunityBodyFormat bodyFormat, String sourceRoadmapId, VideoView video) {}
    public record SubmissionView(String postId, SubmissionKind kind, LocalDateTime submittedAt, String topicId,
            String topicName, String authorId, String authorName, CommunityAuthorRole authorRole,
            CommunityPostType postType, String title, String body, CommunityBodyFormat bodyFormat,
            String sourceRoadmapId, CurrentContent current, String rejectionReason, VideoView video) {}
    public record ReportItem(CommunityReportReason reason, String note) {}
    public record ReportGroupView(CommunityTargetType targetType, String targetId, String postId, long reportCount,
            List<ReportItem> reports, LocalDateTime lastReportedAt, String excerpt, String title, String authorId,
            String authorName, boolean hidden, boolean deleted, boolean open) {}
}
