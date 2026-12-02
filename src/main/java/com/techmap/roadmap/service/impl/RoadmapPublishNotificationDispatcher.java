package com.techmap.roadmap.service.impl;

import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.Classroom;
import com.techmap.roadmap.entity.RoadmapPublishEvent;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.roadmap.messaging.NotificationEventMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Delivers committed roadmap change events; notification consumer deduplicates retries per learner/allocation. */
@Slf4j
@Component
@RequiredArgsConstructor
public class RoadmapPublishNotificationDispatcher {
    private final MongoTemplate mongo;
    private final NotificationStreamPublisher publisher;

    @Scheduled(fixedDelayString = "${app.roadmap.publish-notification-dispatch-interval-ms:3000}")
    public synchronized void dispatchPending() {
        List<RoadmapPublishEvent> pending = mongo.find(Query.query(Criteria.where("deliveryStatus").is("PENDING")
                .and("publishedEventId").ne(null)), RoadmapPublishEvent.class);
        for (RoadmapPublishEvent event : pending) {
            try {
                dispatch(event);
                mongo.updateFirst(Query.query(Criteria.where("_id").is(event.getId())
                                .and("deliveryStatus").is("PENDING")),
                        new Update().set("deliveryStatus", "SENT"), RoadmapPublishEvent.class);
                mongo.updateFirst(Query.query(Criteria.where("_id").is(event.getRoadmapId())
                                .and("outboxEntries.id").is(event.getId())),
                        new Update().set("outboxEntries.$.deliveryStatus", "SENT")
                                .set("lastPublishDeliveryStatus", "SENT"), RoadmapPublishedCurrent.class);
            } catch (Exception failure) {
                log.warn("Roadmap notification event remains pending for retry: eventId={}", event.getId(), failure);
            }
        }
        dispatchPlacementOutbox();
        dispatchRedoRequirements();
    }

    private void dispatchRedoRequirements() {
        List<com.techmap.learning.entity.LearningRedoRequirement> pending = mongo.find(Query.query(
                Criteria.where("notificationStatus").is("PENDING")), com.techmap.learning.entity.LearningRedoRequirement.class);
        for (var requirement : pending) {
            try {
                ClassRoadmapAllocation allocation = mongo.findById(requirement.getAllocationId(), ClassRoadmapAllocation.class);
                Classroom classroom = allocation == null ? null : mongo.findById(allocation.getClassId(), Classroom.class);
                if (!com.techmap.classes.ClassAllocationAudience.includes(mongo, allocation, classroom, requirement.getStudentId())) {
                    mongo.updateFirst(Query.query(Criteria.where("_id").is(requirement.getId()).and("notificationStatus").is("PENDING")),
                            new Update().set("notificationStatus", "SKIPPED"), com.techmap.learning.entity.LearningRedoRequirement.class);
                    continue;
                }
                RoadmapPublishedCurrent current = mongo.findById(requirement.getRoadmapId(), RoadmapPublishedCurrent.class);
                String roadmapName = current == null || !StringUtils.hasText(current.getName()) ? "roadmap" : current.getName();
                Map<String, String> metadata = new LinkedHashMap<>();
                metadata.put("eventId", "redo:" + requirement.getId() + ":" + requirement.getStudentId());
                metadata.put("allocationId", requirement.getAllocationId());
                metadata.put("roadmapId", requirement.getRoadmapId());
                metadata.put("roadmapName", roadmapName);
                metadata.put("changeSummary", "Your teacher requested that you complete an updated learning activity again.");
                metadata.put("redoRequirementId", requirement.getId());
                publisher.publish(NotificationEventMessage.builder().templateKey("ROADMAP_UPDATED")
                        .originService("roadmap-service").receiverUserId(requirement.getStudentId())
                        .referenceType("CLASS_ALLOCATION").referenceId(com.techmap.classes.ClassAllocationReference.encode(allocation)).metadata(metadata).build());
                mongo.updateFirst(Query.query(Criteria.where("_id").is(requirement.getId())
                                .and("notificationStatus").is("PENDING")),
                        new Update().set("notificationStatus", "SENT"), com.techmap.learning.entity.LearningRedoRequirement.class);
            } catch (Exception failure) {
                log.warn("Redo notification remains pending for retry: requirementId={}", requirement.getId(), failure);
            }
        }
    }

    private void dispatchPlacementOutbox() {
        List<ClassActivityPlacement> pending = mongo.find(
                Query.query(Criteria.where("events.deliveryStatus").is("PENDING")), ClassActivityPlacement.class);
        for (ClassActivityPlacement placement : pending) {
            if (placement.getEvents() == null) continue;
            for (ClassActivityPlacement.ChangeEvent event : placement.getEvents()) {
                if (!"PENDING".equals(event.getDeliveryStatus())) continue;
                try {
                    ClassRoadmapAllocation allocation = mongo.findById(placement.getAllocationId(), ClassRoadmapAllocation.class);
                    Classroom classroom = allocation == null ? null : mongo.findById(allocation.getClassId(), Classroom.class);
                    RoadmapPublishedCurrent current = mongo.findById(placement.getRoadmapId(), RoadmapPublishedCurrent.class);
                    String roadmapName = current == null || current.getName() == null ? "roadmap" : current.getName();
                    if (classroom != null && classroom.getStudents() != null) {
                        for (Classroom.Student student : com.techmap.classes.ClassAllocationAudience.recipients(mongo, allocation, classroom)) {
                            if (student == null || !StringUtils.hasText(student.userId())) continue;
                            Map<String, String> metadata = new LinkedHashMap<>();
                            metadata.put("eventId", "placement:" + placement.getId() + ":" + event.getRequestId()
                                    + ":" + placement.getAllocationId() + ":" + student.userId());
                            metadata.put("allocationId", placement.getAllocationId());
                            metadata.put("roadmapId", placement.getRoadmapId());
                            metadata.put("roadmapName", roadmapName);
                    String changeSummary = switch (event.getEventType() == null ? "" : event.getEventType()) {
                        case "PLACEMENT_REMOVED" -> "A class-only quiz was removed from a node.";
                        case "PLACEMENT_RESTORED" -> "A class-only quiz was added back to a node.";
                        default -> "A class-only learning activity was replaced.";
                    };
                    metadata.put("changeSummary", changeSummary);
                            publisher.publish(NotificationEventMessage.builder().templateKey("ROADMAP_UPDATED")
                                    .originService("roadmap-service").receiverUserId(student.userId())
                                    .referenceType("CLASS_ALLOCATION").referenceId(com.techmap.classes.ClassAllocationReference.encode(allocation))
                                    .metadata(metadata).build());
                        }
                    }
                    mongo.updateFirst(Query.query(Criteria.where("_id").is(placement.getId())
                                    .and("events.requestId").is(event.getRequestId())
                                    .and("events.deliveryStatus").is("PENDING")),
                            new Update().set("events.$.deliveryStatus", "SENT"), ClassActivityPlacement.class);
                } catch (Exception failure) {
                    log.warn("Class placement notification event remains pending for retry: placementId={}, requestId={}",
                            placement.getId(), event.getRequestId(), failure);
                }
            }
        }
    }

    private void dispatch(RoadmapPublishEvent event) {
        if (event.getAffectedAllocationIds() == null || event.getAffectedAllocationIds().isEmpty()) return;
        List<ClassRoadmapAllocation> allocations = mongo.find(
                Query.query(Criteria.where("_id").in(event.getAffectedAllocationIds())
                        .and("roadmapId").is(event.getRoadmapId())), ClassRoadmapAllocation.class);
        RoadmapPublishedCurrent current = mongo.findById(event.getRoadmapId(), RoadmapPublishedCurrent.class);
        String roadmapName = current == null ? "roadmap" : current.getName();
        String summary = summarize(event);
        for (ClassRoadmapAllocation allocation : allocations) {
            Classroom classroom = mongo.findById(allocation.getClassId(), Classroom.class);
            if (classroom == null || classroom.getStudents() == null) continue;
            for (Classroom.Student student : com.techmap.classes.ClassAllocationAudience.recipients(mongo, allocation, classroom)) {
                if (student == null || !StringUtils.hasText(student.userId())) continue;
                Map<String, String> metadata = new LinkedHashMap<>();
                metadata.put("eventId", event.getId() + ":" + allocation.getId() + ":" + student.userId());
                metadata.put("allocationId", allocation.getId());
                metadata.put("roadmapId", event.getRoadmapId());
                metadata.put("roadmapName", roadmapName == null ? "roadmap" : roadmapName);
                metadata.put("changeSummary", summary);
                publisher.publish(NotificationEventMessage.builder().templateKey("ROADMAP_UPDATED")
                        .originService("roadmap-service").receiverUserId(student.userId())
                        .referenceType("CLASS_ALLOCATION").referenceId(com.techmap.classes.ClassAllocationReference.encode(allocation)).metadata(metadata).build());
            }
        }
    }

    private String summarize(RoadmapPublishEvent event) {
        if (event.getChanges() == null || event.getChanges().isEmpty()) return "The learning roadmap has been updated.";
        List<String> labels = event.getChanges().stream().map(change -> switch (change.getType() == null ? "" : change.getType()) {
            case "NODE_ADDED" -> "A learning topic was added";
            case "NODE_UPDATED" -> "A learning topic was updated";
            case "NODE_REMOVED" -> "A learning topic was removed";
            case "ACTIVITY_ADDED" -> "A learning activity was added";
            case "ACTIVITY_UPDATED" -> "A learning activity was updated";
            case "ACTIVITY_REMOVED" -> "A learning activity was removed";
            case "CLASS_ACTIVITY_MOVED" -> "A class-only activity was moved to a valid roadmap location";
            case "CLASS_ACTIVITY_HIDDEN" -> "A class-only activity was hidden because its node was removed";
            case "ROADMAP_UPDATED" -> "The roadmap details were updated";
            case "ROADMAP_PUBLISHED" -> "The learning roadmap is now available";
            default -> null;
        }).filter(Objects::nonNull).distinct().toList();
        return labels.isEmpty() ? "The learning roadmap has been updated." : String.join("; ", labels) + ".";
    }
}
