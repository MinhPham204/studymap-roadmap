package com.techmap.learning.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.annotation.Id;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class AssignmentReviewNotificationOutbox {
    private final MongoTemplate mongo;
    private final NotificationStreamPublisher publisher;
    private final ObjectMapper objectMapper;

    @Document("AssignmentReviewNotification")
    public record Entry(@Id String id, String studentId, Reference reference, Instant createdAt) {
        public static Entry from(AssignmentSubmission submission, String roadmapId) {
            return new Entry(UUID.randomUUID().toString(), submission.getStudentId(),
                    new Reference(roadmapId, submission.getAssignmentId(), submission.getAllocationId(),
                            submission.getLogicalActivityId()), Instant.now());
        }
    }

    public record Reference(String roadmapId, String assignmentId, String allocationId, String logicalActivityId) {}

    @Scheduled(fixedDelayString = "${app.assignment-review.notification-interval-ms:3000}")
    public void dispatchPending() {
        var pending = new Query().with(Sort.by("createdAt")).limit(100);
        for (var entry : mongo.find(pending, Entry.class)) {
            try {
                publisher.publish(NotificationEventMessage.builder()
                        .templateKey("CLASS_LEARNING_ALERT")
                        .originService("roadmap-service")
                        .receiverUserId(entry.studentId())
                        .referenceType("ASSIGNMENT_REVIEW")
                        .referenceId(objectMapper.writeValueAsString(entry.reference()))
                        .metadata(Map.of("eventId", entry.id(), "alertType", "ASSIGNMENT_REVIEWED"))
                        .build());
                mongo.remove(Query.query(Criteria.where("_id").is(entry.id())), Entry.class);
            } catch (Exception failure) {
                log.warn("Assignment review notification remains queued: eventId={}", entry.id(), failure);
            }
        }
    }
}
