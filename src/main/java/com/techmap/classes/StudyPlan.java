package com.techmap.classes;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.Document;
import java.util.List;

@Data
@Document("AllocationStudyPlan")
public class StudyPlan {
    @Id private String id;
    private String classId;
    private String allocationId;
    private String versionId;
    private boolean configured;
    private java.time.Instant configuredAt;
    private List<Activity> activities;
    @Version private Long revision;
    public record Activity(String key, String kind, String nodeId, String title, String url,
                           boolean required, double durationSeconds, List<String> quizIds) {}
    public record SaveRequest(List<Activity> activities, Long revision) {}
}
