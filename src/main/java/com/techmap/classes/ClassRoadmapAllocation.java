package com.techmap.classes;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("ClassRoadmapAllocation")
@CompoundIndex(name = "idx_class_roadmap_allocation", def = "{'classId': 1, 'roadmapId': 1}")
public class ClassRoadmapAllocation {
    @Id private String id;
    private String classId;
    private String roadmapId;
    private String migrationId;
    private String roadmapVersionId;
    private List<ClassRoadmapVersionHistoryEntry> versionHistory;
    private String assignedBy;
    private Instant createdAt;
    private Instant updatedAt;
}
