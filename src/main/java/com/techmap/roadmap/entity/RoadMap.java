package com.techmap.roadmap.entity;

import com.techmap.shared.entity.BaseDocument;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ECreationSource;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.DBRef;
import org.springframework.data.mongodb.core.mapping.Document;

import java.util.ArrayList;
import java.util.List;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "RoadMap")
@CompoundIndexes({
        @CompoundIndex(name = "idx_roadmap_owner", def = "{'ownerId': 1, 'is_deleted': 1}"),
        @CompoundIndex(name = "idx_roadmap_scope", def = "{'scope': 1, 'is_deleted': 1}"),
        @CompoundIndex(name = "idx_roadmap_permission_user", def = "{'permissions.userId': 1, 'is_deleted': 1}"),
        @CompoundIndex(name = "idx_roadmap_node", def = "{'nodes.nodeId': 1, 'is_deleted': 1}")
})
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadMap extends BaseDocument {
    Long sourceRevision; // null for legacy documents; advanced by every repository/realtime write
    Long realtimeMillis;
    Long realtimeSequence;
    Long knowledgeCheckFence;
    String ownerId; // token
    /** Entitlement period that paid for creating this roadmap; legacy roadmaps stay outside later quotas. */
    String creationPeriodId;
    String name;
    String description;
    @Builder.Default
    List<Node> nodes = new ArrayList<>();
    @Builder.Default
    List<Edge> edges = new ArrayList<>();
    // Access status
    @Builder.Default
    EAccessStatusRoadmap scope = EAccessStatusRoadmap.GROUP;
    // Permission of user
    @Builder.Default
    List<RoadMapAccessPermission> permissions = new ArrayList<>();
    // Link image of roadmap
    @Builder.Default
    String imageUrl = "";
    @Builder.Default
    ECreationSource creationSource = ECreationSource.MANUAL;
    @DBRef
    RoadmapCategory category;
    @Builder.Default
    List<RoadmapResource> resources = new ArrayList<>();
}
