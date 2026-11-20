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
    private String title;
    private String body;
    private String bodyFormat;
    private List<Delivery> deliveries;
    private boolean deliveryPending;
    private List<String> deliveredEventIds = new ArrayList<>();
    public record Delivery(String eventId, long revision, String userId, String enrollmentId, Instant joinedAt) {}
    private Instant createdAt;
    private Instant updatedAt;
    private Long revision;
    private boolean pinned;
    private Instant deletedAt;
    private String createFingerprint;
    private List<MutationReceipt> mutations = new ArrayList<>();
    private List<ClassAuditEvent> auditEvents = new ArrayList<>();
    public record MutationReceipt(String requestId, String fingerprint,
                                  ClassAnnouncementDtos.AnnouncementResponse result) {}
    private List<Classroom.Student> recipients = new ArrayList<>();
    private List<String> sentUserIds = new ArrayList<>();
}
