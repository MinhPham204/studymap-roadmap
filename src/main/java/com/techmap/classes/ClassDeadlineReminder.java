package com.techmap.classes;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import java.time.Instant;

/** Durable reminder outbox; its deterministic _id prevents duplicate scheduling. */
@Data @Builder @NoArgsConstructor @AllArgsConstructor
@Document("ClassDeadlineReminder")
public class ClassDeadlineReminder {
    @Id private String id;
    private String allocationId;
    private String studentId;
    private String enrollment;
    private String target;
    private Instant deadlineAt;
    private String alertType;
    private String deliveryStatus;
    private Instant createdAt;
}
