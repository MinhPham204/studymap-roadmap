package com.techmap.classes;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClassRoadmapVersionHistoryEntry {
    private String roadmapVersionId;
    private Instant changedAt;
    private String changedBy;
    private ChangeType changeType;

    public enum ChangeType {
        ASSIGNED,
        SWITCHED,
        LEGACY_BASELINE,
        LEARNING_EVIDENCE
    }
}
