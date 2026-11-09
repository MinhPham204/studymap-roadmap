package com.techmap.roadmap.entity;

import com.techmap.shared.entity.BaseDocument;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document(collection = "RoadMapCategoryGroup")
public class RoadmapCategoryGroup extends BaseDocument {
    @Indexed(unique = true)
    String name;
}
