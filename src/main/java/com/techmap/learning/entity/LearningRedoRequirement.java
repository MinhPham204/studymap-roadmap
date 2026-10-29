package com.techmap.learning.entity;

import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** An explicit, allocation-scoped request to complete a changed activity again. */
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
@Document("LearningRedoRequirement")
@CompoundIndex(name = "idx_redo_allocation_activity_event_student", def = "{'allocationId':1,'logicalActivityId':1,'changeEventId':1,'studentId':1}", unique = true)
public class LearningRedoRequirement {
    @Id private String id;
    private String allocationId;
    private String roadmapId;
    private String logicalActivityId;
    private String changeEventId;
    private String studentId;
    private String assetId;
    private RoadmapActivityAttachment.AssetType assetType;
    private String requestedBy;
    private String reason;
    private Instant createdAt;
    @Builder.Default private Status status = Status.PENDING;
    @Builder.Default private String notificationStatus = "PENDING";
    private String completedResultId;
    private Instant completedAt;

    public enum Status { PENDING, COMPLETED }
}
