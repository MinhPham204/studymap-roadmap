package com.techmap.classes;

import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

@Component @RequiredArgsConstructor @Slf4j
public class ClassDeadlineReminderScheduler {
    private final MongoTemplate mongo;
    private final ClassRoadmapAllocationService allocations;
    private final RoadmapVersionService versions;
    private final NotificationStreamPublisher publisher;

    // D12: in-app reminders at 08:00 UTC+7, within 24 hours and after the deadline.
    @Scheduled(cron = "${app.class-deadline.reminder-cron:0 0 8 * * *}", zone = "Asia/Bangkok")
    public void scheduleDaily() { enqueueAt(Instant.now()); }

    public void enqueueAt(Instant now) {
        for (var allocation : mongo.find(new Query(), ClassRoadmapAllocation.class)) {
            if (allocation.getDeadlineAt() == null && empty(allocation.getNodeDeadlines()) && empty(allocation.getActivityDeadlines())) continue;
            try {
                var classroom = mongo.findById(allocation.getClassId(), Classroom.class);
                if (classroom == null) continue;
                var recipients = ClassAllocationAudience.recipients(mongo, allocation, classroom);
                for (var target : currentTargets(allocation, classroom).entrySet()) {
                    Instant deadline = target.getValue();
                    String type = !deadline.isAfter(now) ? "OVERDUE"
                            : !deadline.isAfter(now.plus(Duration.ofHours(24))) ? "DUE_SOON" : null;
                    if (type == null) continue;
                    for (var student : recipients) {
                        String enrollment = enrollment(student);
                        String id = key(allocation.getId(), student.userId(), enrollment, target.getKey(), deadline, type);
                        try {
                            mongo.insert(ClassDeadlineReminder.builder().id(id).allocationId(allocation.getId())
                                    .studentId(student.userId()).enrollment(enrollment).target(target.getKey()).deadlineAt(deadline)
                                    .alertType(type).deliveryStatus("PENDING").createdAt(now).build());
                        } catch (DuplicateKeyException alreadyScheduled) { /* Keep the existing delivery state. */ }
                    }
                }
            } catch (RuntimeException unavailable) {
                log.warn("Could not schedule class deadline reminders for allocation {}", allocation.getId());
            }
        }
    }

    @Scheduled(fixedDelayString = "${app.class-deadline.delivery-interval-ms:5000}")
    public synchronized void dispatchPending() {
        for (var reminder : mongo.find(Query.query(Criteria.where("deliveryStatus").is("PENDING")), ClassDeadlineReminder.class)) {
            try {
                var allocation = mongo.findById(reminder.getAllocationId(), ClassRoadmapAllocation.class);
                var classroom = allocation == null ? null : mongo.findById(allocation.getClassId(), Classroom.class);
                var student = ClassAllocationAudience.recipients(mongo, allocation, classroom).stream()
                        .filter(item -> Objects.equals(item.userId(), reminder.getStudentId())
                                && Objects.equals(enrollment(item), reminder.getEnrollment())).findFirst().orElse(null);
                if (student == null || !Objects.equals(currentTargets(allocation, classroom).get(reminder.getTarget()), reminder.getDeadlineAt())
                        || "DUE_SOON".equals(reminder.getAlertType()) && !reminder.getDeadlineAt().isAfter(Instant.now())) {
                    mark(reminder, "SKIPPED");
                    continue;
                }
                publisher.publish(NotificationEventMessage.builder().templateKey("CLASS_LEARNING_ALERT").originService("roadmap-service")
                        .receiverUserId(student.userId()).referenceType("CLASS_ALLOCATION")
                        .referenceId(ClassAllocationReference.encode(allocation)).metadata(Map.of(
                                "eventId", reminder.getId(), "alertType", reminder.getAlertType(),
                                "deadlineAt", reminder.getDeadlineAt().toString())).build());
                mark(reminder, "SENT");
            } catch (RuntimeException unavailable) {
                log.warn("Class deadline reminder remains pending: {}", reminder.getId());
            }
        }
    }

    private Map<String, Instant> currentTargets(ClassRoadmapAllocation allocation, Classroom classroom) {
        var published = versions.getCurrent(allocation.getRoadmapId());
        var result = new LinkedHashMap<String, Instant>();
        if (allocation.getDeadlineAt() != null) result.put("ALLOCATION", allocation.getDeadlineAt());
        if (!empty(allocation.getNodeDeadlines()) && published.nodes() != null) {
            for (var node : published.nodes()) {
                Instant deadline = allocation.getNodeDeadlines().get(node.getNodeId());
                if (deadline != null) result.put("NODE:" + node.getNodeId(), deadline);
            }
        }
        if (!empty(allocation.getActivityDeadlines())) {
            for (var item : allocations.learningItems(classroom.getId(), allocation.getId(), classroom.getOwnerId())) {
                Instant deadline = allocation.getActivityDeadlines().get(item.logicalActivityId());
                if (deadline != null) result.put("ACTIVITY:" + item.logicalActivityId(), deadline);
            }
        }
        return result;
    }

    private void mark(ClassDeadlineReminder reminder, String status) {
        mongo.updateFirst(Query.query(Criteria.where("_id").is(reminder.getId()).and("deliveryStatus").is("PENDING")),
                new Update().set("deliveryStatus", status), ClassDeadlineReminder.class);
    }
    private static boolean empty(Map<?, ?> values) { return values == null || values.isEmpty(); }
    private static String enrollment(Classroom.Student student) {
        return student.enrollmentId() != null ? student.enrollmentId() : Objects.toString(student.joinedAt(), "legacy");
    }
    private static String key(String allocation, String student, String enrollment, String target, Instant deadline, String type) {
        try {
            return "deadline:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(
                    String.join("\n", allocation, student, enrollment, target, deadline.toString(), type).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
