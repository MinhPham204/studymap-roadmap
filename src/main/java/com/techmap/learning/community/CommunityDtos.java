package com.techmap.learning.community;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDateTime;
import jakarta.validation.constraints.*;

public final class CommunityDtos {
    private CommunityDtos() {}
    public record TopicRequest(@NotBlank @Size(max=100) String name, @Size(max=500) String description) {}
    public record PostRequest(@NotNull CommunityPostType postType, @NotBlank @Size(max=200) String title,
            @NotBlank @Size(max=100000) String body, String sourceRoadmapId, CommunityBodyFormat bodyFormat) {
        public PostRequest(CommunityPostType type,String title,String body,String source) { this(type,title,body,source,null); }
    }
    public record EditPostRequest(@NotBlank @Size(max=200) String title,
            @NotBlank @Size(max=100000) String body, String sourceRoadmapId, CommunityBodyFormat bodyFormat) {
        public EditPostRequest(String title,String body,String source) { this(title,body,source,null); }
    }
    public record ReplyRequest(@NotBlank @Size(max=5000) String body) {}
    public record TopicView(String id, String name, String description) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SourceView(String roadmapId, String status, String name, String description) {}
    public record PostView(String id, String topicId, CommunityPostType postType, String title, String body,
            String authorId, String authorName, long replyCount, LocalDateTime createdAt,
            LocalDateTime updatedAt, SourceView source, boolean mine, String topicName, CommunityBodyFormat bodyFormat) {}
    public record ReplyView(String id, String postId, String authorId, String authorName, String body,
            LocalDateTime createdAt, LocalDateTime updatedAt, boolean mine) {}
}
