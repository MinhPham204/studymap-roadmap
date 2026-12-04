package com.techmap.roadmap.entity;

import com.techmap.shared.entity.BaseDocument;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ENodeStatus;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "NodeProgressTracking")
@CompoundIndex(name = "idx_node_progress_user_roadmap", def = "{'userId': 1, 'roadmapId': 1}")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class NodeProgressTracking extends BaseDocument {
    String nodeId;
    String roadmapId;
    String userId;
    String allocationId;
    String roadmapVersionId;
    /** Identifies statuses derived by the server from current learning evidence. */
    String completionSource;
    @Builder.Default
    ENodeStatus trackingStatus = ENodeStatus.PENDING;
}
