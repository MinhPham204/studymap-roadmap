package com.techmap.roadmap.entity;

import com.techmap.shared.entity.BaseDocument;
import com.techmap.roadmap.enums.EReactionContent;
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
@Document(collection = "Reaction")
@FieldDefaults(level = AccessLevel.PRIVATE)
@CompoundIndexes({
    @CompoundIndex(name = "idx_reaction_roadmap_active_created", def = "{'roadmapId': 1, 'is_deleted': 1, 'created_date': 1}"),
    @CompoundIndex(name = "idx_reaction_comment_active_created", def = "{'commentId': 1, 'is_deleted': 1, 'created_date': 1}"),
    @CompoundIndex(name = "ux_reaction_user_roadmap", def = "{'userId': 1, 'roadmapId': 1}", unique = true, sparse = true),
    @CompoundIndex(name = "ux_reaction_user_comment", def = "{'userId': 1, 'commentId': 1}", unique = true, sparse = true)
})
public class Reaction extends BaseDocument {
  String userId;
  EReactionContent content;

  @Field(write = Field.Write.NON_NULL)
  String roadmapId;

  @Field(write = Field.Write.NON_NULL)
  String commentId;
}