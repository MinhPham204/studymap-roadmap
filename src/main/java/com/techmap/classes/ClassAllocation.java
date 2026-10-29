package com.techmap.classes;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.Document;
import java.time.Instant;
import java.util.List;
import static com.techmap.classes.AllocationDtos.*;

@Data
@Document("ClassAllocation")
public class ClassAllocation {
    @Id private String id;
    private String classId;
    private String roadmapId;
    private String versionId;
    private String groupId;
    private List<String> contentKeys;
    private java.util.Map<String, List<String>> versionContents = new java.util.HashMap<>();
    private String completionRequirements;
    private Schedule schedule;
    private Instant createdAt;
    private java.util.List<Notice> notices = new java.util.ArrayList<>();
    @Version private Long revision;
    public record Notice(String eventId, String title, String body, Instant createdAt,
                         List<Classroom.Student> recipients) {}
}
