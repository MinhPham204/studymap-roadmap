package com.techmap.classes;

import com.techmap.learning.entity.LearningScope;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import java.time.Instant;

@Data
@Document("ScopedResourceLearningState")
public class StudyResourceState {
    @Id private String id;
    private String userId;
    private LearningScope scope;
    private Instant openedAt;
    private Instant confirmedAt;
}
