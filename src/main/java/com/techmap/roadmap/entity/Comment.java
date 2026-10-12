package com.techmap.roadmap.entity;

import com.techmap.shared.entity.BaseDocument;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "Comment")
@FieldDefaults(level = AccessLevel.PRIVATE)
@CompoundIndexes({
    @CompoundIndex(name = "idx_comment_roadmap_active_created", def = "{'roadmapId': 1, 'is_deleted': 1, 'created_date': 1}"),
    @CompoundIndex(name = "idx_comment_node_active_created", def = "{'roadmapId': 1, 'nodeId': 1, 'is_deleted': 1, 'created_date': 1}")
})
public class Comment extends BaseDocument {
  String roadmapId;

  @Field(write = Field.Write.NON_NULL)
  String nodeId;

  @Field(write = Field.Write.NON_NULL)
  String replyTo;

  String userId;
  String content;
}