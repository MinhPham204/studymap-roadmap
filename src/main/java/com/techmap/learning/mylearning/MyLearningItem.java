package com.techmap.learning.mylearning;

import com.techmap.learning.entity.BaseModel;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Getter
@Setter
@Document("MyLearningItem")
public class MyLearningItem extends BaseModel {
    @Field("user_id")
    private String userId;
    @Field("roadmap_id")
    private String roadmapId;
    @Field("node_id")
    private String nodeId;
    @Field("target_type")
    private MyLearningTargetType targetType;
    @Field("resource_url")
    private String resourceUrl;
    @Field("resource_title")
    private String resourceTitle;
    @Field("allocation_id")
    private String allocationId;
    @Field("class_id")
    private String classId;
    @Field("bookmarked")
    private Boolean bookmarked;
    @Field("needs_review")
    private Boolean needsReview;
    @Field("note")
    private String note;
    @Field("roadmap_name")
    private String roadmapName;
    @Field("node_label")
    private String nodeLabel;
    @Field("source_publish_event_id")
    private String sourcePublishEventId;
}
