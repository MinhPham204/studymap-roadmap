package com.techmap.roadmap.entity;

import com.techmap.shared.entity.BaseDocument;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "RoadmapNote")
@FieldDefaults(level = AccessLevel.PRIVATE)
@CompoundIndexes({
    @CompoundIndex(name = "idx_roadmap_note_user_unique", def = "{'roadmapId': 1, 'userId': 1}", unique = true),
    @CompoundIndex(name = "idx_roadmap_note_list", def = "{'roadmapId': 1, 'is_deleted': 1, 'created_date': -1}")
})
public class RoadmapNote extends BaseDocument {

  @NotBlank(message = "Roadmap ID cannot be blank")
  @Indexed
  @Field("roadmap_id")
  String roadmapId;

  @NotBlank(message = "User ID cannot be blank")
  @Indexed
  @Field("user_id")
  String userId;

  @NotBlank(message = "Note content cannot be blank")
  @Size(max = 50000, message = "Note content cannot exceed 50,000 characters")
  String content;
}
