package com.techmap.classes;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import java.time.Instant;
import java.util.List;

@Data
@Document("ClassLearningAlert")
public class LearningAlert {
    @Id private String id;
    private String classId;
    private String studentId;
    private String receiverId;
    @com.fasterxml.jackson.annotation.JsonIgnore private String enrollmentId;
    private String studentName;
    private String type;
    private String allocationId;
    private String versionId;
    private String nodeId;
    private String nodeLabel;
    private List<String> missing;
    private Instant basis;
    private Instant createdAt;
    private Instant sentAt;
}
