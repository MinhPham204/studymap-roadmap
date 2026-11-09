package com.techmap.learning.community;

import com.techmap.learning.entity.BaseModel;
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
}
