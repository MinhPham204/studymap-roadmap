package com.techmap.roadmap.entity;


import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.enums.ENodeType;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.bson.BsonDocument;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.List;
import java.util.Map;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class Node{
    String nodeId;
    String label;
    String content;
    ENodeType nodeType;
    List<ResourceNode> resources;
    Map<String,Object> style;
}
