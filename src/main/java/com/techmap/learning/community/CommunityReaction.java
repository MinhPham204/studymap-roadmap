package com.techmap.learning.community;

import java.time.LocalDateTime;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

/** One like. Unique per (target_type, target_id, user_id). */
@Getter
@Setter
@Document("CommunityReaction")
public class CommunityReaction {
    @Id
    private String id;
    @Field("target_type")
    private CommunityTargetType targetType;
    @Field("target_id")
    private String targetId;
    @Field("post_id")
    private String postId;
    @Field("user_id")
    private String userId;
    @Field("created_at")
    private LocalDateTime createdAt;
}
