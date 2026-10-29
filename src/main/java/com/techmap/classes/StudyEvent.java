package com.techmap.classes;

import com.techmap.learning.entity.LearningScope;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;
import java.time.Instant;

@Data
@Document("ScopedStudyEvent")
@CompoundIndex(name = "study_scope_user", def = "{'scope.allocationId':1,'scope.versionId':1,'userId':1,'receivedAt':1}")
public class StudyEvent {
    @Id private String id;
    private String userId;
    private LearningScope scope;
    private String nodeId;
    private Instant receivedAt;
    private long creditedMillis;
    private Double rangeStart;
    private Double rangeEnd;
}
