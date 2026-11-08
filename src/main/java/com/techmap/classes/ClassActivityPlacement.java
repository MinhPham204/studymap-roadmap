package com.techmap.classes;

import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document("ClassActivityPlacement")
@CompoundIndex(name = "idx_allocation_activity_placement", def = "{'allocationId':1,'active':1,'position':1}")
public class ClassActivityPlacement {
    @Id String id;
    String creationRequestId;
    String creationRequestFingerprint;
    String logicalActivityId;
    /** True when this allocation replaces the shared Published asset at the same logical activity. */
    boolean overridesSharedActivity;
    String allocationId;
    String roadmapId;
    RoadmapActivityAttachment.Scope scope;
    String nodeId;
    RoadmapActivityAttachment.AssetType assetType;
    String assetId;
    int position;
    List<String> requiredVideoResourceIds;
    String createdBy;
    Instant createdAt;
    Instant updatedAt;
    @Builder.Default boolean active = true;
    List<ChangeEvent> events;

    @Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ChangeEvent {
        String requestId;
        String eventType;
        String oldAssetId;
        String newAssetId;
        String actorId;
        Instant createdAt;
        String deliveryStatus;
    }
}
