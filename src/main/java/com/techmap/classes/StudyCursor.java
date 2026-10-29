package com.techmap.classes;

import com.techmap.learning.entity.LearningScope;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import java.time.Instant;

@Data
@Document("StudyActivityCursor")
public class StudyCursor {
    @Id private String id;
    private LearningScope scope;
    private Instant receivedAt;
    private Double position;
    private boolean playing;
    private double playbackRate;
}
