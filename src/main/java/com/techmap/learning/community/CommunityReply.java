package com.techmap.learning.community;

import com.techmap.learning.entity.BaseModel;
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
}
