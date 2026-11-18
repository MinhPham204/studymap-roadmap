package com.techmap.classes;

import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.Map;

@Component @RequiredArgsConstructor @Slf4j
public class ClassAllocationNotificationDispatcher {
    private final MongoTemplate mongo;
    private final NotificationStreamPublisher publisher;

    @Scheduled(fixedDelayString = "${app.class-allocation.notification-interval-ms:3000}")
    public synchronized void dispatchPending() {
        for (var allocation : mongo.find(Query.query(Criteria.where("events.deliveryStatus").is("PENDING")), ClassRoadmapAllocation.class)) {
            if (allocation.getEvents() == null) continue;
            for (var event : allocation.getEvents()) {
                if (!"PENDING".equals(event.getDeliveryStatus())) continue;
                try {
                    var classroom = mongo.findById(allocation.getClassId(), Classroom.class);
                    String summary = switch (event.getType()) {
                        case "ALLOCATION_CREATED" -> "A learning roadmap was assigned to your class.";
                        case "SCHEDULE_UPDATED" -> "The schedule for a class roadmap was updated.";
                        default -> "The learning requirements for a class roadmap were updated.";
                    };
                    boolean scheduleEvent = "SCHEDULE_UPDATED".equals(event.getType()) && event.isScheduleSnapshot();
                    boolean deadlineEvent = scheduleEvent && event.isDeadlineChanged();
                    boolean currentSchedule = !scheduleEvent || java.util.Objects.equals(event.getStartAt(), allocation.getStartAt())
                            && java.util.Objects.equals(event.getDeadlineAt(), allocation.getDeadlineAt())
                            && java.util.Objects.equals(event.getNodeDeadlines(), allocation.getNodeDeadlines())
                            && java.util.Objects.equals(event.getActivityDeadlines(), allocation.getActivityDeadlines());
                    var dates = new java.util.ArrayList<java.time.Instant>();
                    if (event.getDeadlineAt() != null) dates.add(event.getDeadlineAt());
                    if (event.getNodeDeadlines() != null) dates.addAll(event.getNodeDeadlines().values());
                    if (event.getActivityDeadlines() != null) dates.addAll(event.getActivityDeadlines().values());
                    String nearestDeadline = dates.stream().min(java.util.Comparator.naturalOrder()).map(java.time.Instant::toString).orElse("");
                    for (var student : ClassAllocationAudience.recipients(mongo, allocation, classroom)) {
                        if (!currentSchedule) continue;
                        var metadata = new java.util.HashMap<String, String>();
                        metadata.put("eventId", "allocation:" + allocation.getId() + ":" + event.getId() + ":" + student.userId());
                        metadata.put("changeSummary", summary);
                        if (deadlineEvent) {
                            metadata.put("alertType", dates.isEmpty() ? "DEADLINE_REMOVED" : "DEADLINE_ASSIGNED");
                            metadata.put("deadlineAt", nearestDeadline);
                            metadata.put("deadlineCount", Integer.toString(dates.size()));
                        }
                        publisher.publish(NotificationEventMessage.builder().templateKey(deadlineEvent ? "CLASS_LEARNING_ALERT" : "ROADMAP_UPDATED").originService("roadmap-service")
                                .receiverUserId(student.userId()).referenceType("CLASS_ALLOCATION")
                                .referenceId(ClassAllocationReference.encode(allocation)).metadata(metadata).build());
                    }
                    mongo.updateFirst(Query.query(Criteria.where("_id").is(allocation.getId()).and("events.id").is(event.getId())),
                            new Update().set("events.$.deliveryStatus", "SENT"), ClassRoadmapAllocation.class);
                } catch (Exception failure) {
                    log.warn("Allocation event remains pending: allocationId={}, eventId={}", allocation.getId(), event.getId());
                }
            }
        }
    }
}
