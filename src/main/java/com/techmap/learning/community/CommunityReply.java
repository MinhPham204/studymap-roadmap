package com.techmap.learning.community;

import com.techmap.learning.entity.BaseModel;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Getter
@Setter
@Document("CommunityReply")
public class CommunityReply extends BaseModel {
    @Field("post_id")
    private String postId;
    @Field("author_id")
    private String authorId;
    @Field("author_name")
    private String authorName;
    @Field("body")
    private String body;
    @Field("body_format")
    private CommunityBodyFormat bodyFormat;
    @Field("like_count")
    private long likeCount;
    @Field("quoted_reply_id")
    private String quotedReplyId;
    @Field("author_role")
    private CommunityAuthorRole authorRole;
    @Field("hidden")
    private Boolean hidden;
    @Field("hidden_at")
    private LocalDateTime hiddenAt;
    @Field("hidden_by")
    private String hiddenBy;
    /** Storage file ids referenced by the body (images) and, for posts, the clip; absent on older documents. */
    @Field("media_file_ids")
    private java.util.List<String> mediaFileIds;

    public boolean hiddenByModerator() { return Boolean.TRUE.equals(hidden); }
}
