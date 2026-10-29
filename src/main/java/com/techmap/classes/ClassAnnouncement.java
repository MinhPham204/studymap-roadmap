package com.techmap.classes;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
@Document("ClassAnnouncement")
public class ClassAnnouncement {
    @Id private String id;
    @Indexed private String classId;
    private String groupId;
    private String allocationId;
    private String title;
    private String body;
    private Instant createdAt;
    private List<Classroom.Student> recipients = new ArrayList<>();
    private List<String> sentUserIds = new ArrayList<>();
}
