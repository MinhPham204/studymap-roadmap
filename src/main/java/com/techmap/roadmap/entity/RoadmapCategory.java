package com.techmap.roadmap.entity;

import com.techmap.shared.entity.BaseDocument;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "RoadMapCategory")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapCategory extends BaseDocument {
    @Indexed(unique = true)
    String name;
    String description;
    String groupId;
}
