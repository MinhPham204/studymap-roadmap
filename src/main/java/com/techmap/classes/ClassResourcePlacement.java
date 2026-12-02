package com.techmap.classes;

import com.techmap.roadmap.entity.ResourceNode;
import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
@Document("ClassResourcePlacement")
public class ClassResourcePlacement {
    @Id private String id;
    private String allocationId;
    private String roadmapId;
    private String scope;
    private String nodeId;
    private ResourceNode resource;
    private boolean active;
}
