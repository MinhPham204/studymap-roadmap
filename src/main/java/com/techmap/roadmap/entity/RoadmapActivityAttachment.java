package com.techmap.roadmap.entity;

import lombok.*;
import lombok.experimental.FieldDefaults;

/** A stable placement of a reusable learning asset in a roadmap. */
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadmapActivityAttachment {
    String logicalActivityId;
    Scope scope;
    String nodeId;
    AssetType assetType;
    String assetId;
    int position;
    java.util.List<String> requiredVideoResourceIds;

    public enum Scope { ROADMAP, NODE }
    public enum AssetType { QUIZ, ASSIGNMENT, FLASHCARD }
}
