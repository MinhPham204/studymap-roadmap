package com.techmap.learning.community;

import com.techmap.learning.entity.BaseModel;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Getter
@Setter
@Document("CommunityTopic")
public class CommunityTopic extends BaseModel {
    @Field("name")
    private String name;
    @Field("description")
    private String description;
    @Field("created_by")
    private String createdBy;
}
