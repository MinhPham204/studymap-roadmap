package com.techmap.classes;

import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

@Service
@Slf4j
public class LearningAlertService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    private final MongoTemplate mongo;
    private final ClassService classes;
    private final ClassDashboardService dashboards;
    private final NotificationStreamPublisher publisher;
    private final Clock clock;

    @Autowired
    public LearningAlertService(MongoTemplate mongo, ClassService classes, ClassDashboardService dashboards, NotificationStreamPublisher publisher) {
        this(mongo, classes, dashboards, publisher, Clock.systemUTC());
    }
    LearningAlertService(MongoTemplate mongo, ClassService classes, ClassDashboardService dashboards, NotificationStreamPublisher publisher, Clock clock) {
        this.mongo = mongo; this.classes = classes; this.dashboards = dashboards; this.publisher = publisher; this.clock = clock;
    }

    @Scheduled(cron = "0 0 8 * * *", zone = "Asia/Bangkok")
    public void scheduledScan() {
        var now = clock.instant();
        if (now.atZone(ZONE).getHour() != 8 || now.atZone(ZONE).getMinute() != 0) return;
        for (var classroom : mongo.findAll(Classroom.class)) {
            try { scanClass(classroom, now); }
            catch (RuntimeException failed) { log.warn("Learning alert scan pending: classId={}", classroom.getId()); }
        }
    }

    void scanClass(Classroom classroom, Instant now) {
        for (var candidate : candidates(classroom, now)) {
            var saved = mongo.findById(candidate.getId(), LearningAlert.class);
            if (saved == null) {
                try { saved = mongo.insert(candidate); }
                catch (DuplicateKeyException concurrent) { saved = mongo.findById(candidate.getId(), LearningAlert.class); }
            }
            if (saved == null || saved.getSentAt() != null) continue;
            // Re-read membership, requirements and schedule immediately before dispatch.
            var current = mongo.findById(classroom.getId(), Classroom.class);
            if (current == null || candidates(current, now).stream().noneMatch(a -> a.getId().equals(candidate.getId()))) continue;
            try {
                publisher.publish(NotificationEventMessage.builder().templateKey("CLASS_LEARNING_ALERT")
                        .originService("roadmap-service").receiverUserId(saved.getReceiverId())
                        .referenceType("CLASS_LEARNING_ALERT").referenceId(saved.getClassId() + ":" + saved.getId())
                        .metadata(Map.of("eventId", saved.getId(), "alertType", saved.getType())).build());
                mongo.updateFirst(Query.query(Criteria.where("_id").is(saved.getId()).and("sentAt").is(null)),
                        new Update().set("sentAt", now), LearningAlert.class);
            } catch (RuntimeException unavailable) { log.warn("Learning alert delivery pending: alertId={}", saved.getId()); }
        }
    }

    public List<LearningAlert> list(String classId, String userId) {
        var view = classes.detail(classId, userId);
        var classroom = mongo.findById(classId, Classroom.class);
        var valid = candidates(classroom, clock.instant()).stream().collect(java.util.stream.Collectors.toMap(LearningAlert::getId, a -> a));
        return mongo.find(Query.query(Criteria.where("classId").is(classId)), LearningAlert.class).stream()
                .filter(a -> valid.containsKey(a.getId()) && (view.owner() || a.getReceiverId().equals(userId)))
                .map(a -> { var current = valid.get(a.getId()); current.setCreatedAt(a.getCreatedAt()); current.setSentAt(a.getSentAt()); return current; })
                .sorted(Comparator.comparing(LearningAlert::getCreatedAt).reversed()).toList();
    }

    private List<LearningAlert> candidates(Classroom classroom, Instant now) {
        if (classroom == null) return List.of();
        var report = dashboards.report(classroom.getId(), classroom.getOwnerId());
        var result = new ArrayList<LearningAlert>();
        for (var row : report.students()) {
            var enrollment = classroom.getStudents().stream().filter(s -> s.userId().equals(row.studentId())).findFirst().orElse(null);
            if (enrollment == null) continue;
            Instant basis = row.lastActiveAt() == null || row.lastActiveAt().isBefore(enrollment.joinedAt()) ? enrollment.joinedAt() : row.lastActiveAt();
            if (!now.isBefore(basis.plus(Duration.ofDays(7)))) {
                var a = alert(classroom, enrollment, "INACTIVE", classroom.getOwnerId(), basis, now);
                a.setMissing(List.of()); identify(a); result.add(a);
            }
            for (var progress : row.allocations()) {
                var allocation = mongo.findById(progress.allocationId(), ClassAllocation.class);
                if (allocation == null || !progress.configured()) continue;
                // Owner reports can inspect future allocations; notifications cannot.
                if (allocation.getSchedule() != null && allocation.getSchedule().startsAt() != null && allocation.getSchedule().startsAt().isAfter(now)) continue;
                for (var node : progress.nodes()) {
                    if (node.completed() || node.missing().isEmpty() || node.deadline() == null) continue;
                    if (node.deadline().isAfter(now.plus(Duration.ofHours(24)))) continue;
                    var a = alert(classroom, enrollment, now.isAfter(node.deadline()) ? "OVERDUE" : "DUE_SOON", row.studentId(), node.deadline(), now);
                    a.setAllocationId(progress.allocationId()); a.setVersionId(progress.versionId());
                    a.setNodeId(node.nodeId()); a.setNodeLabel(node.label());
                    a.setMissing(node.activities().stream().filter(s -> node.missing().contains(s.activity().key())).map(s -> s.activity().title()).toList()); identify(a); result.add(a);
                }
            }
        }
        return result;
    }
    private LearningAlert alert(Classroom c, Classroom.Student s, String type, String receiver, Instant basis, Instant now) {
        var a = new LearningAlert(); a.setClassId(c.getId()); a.setStudentId(s.userId()); a.setEnrollmentId(s.enrollmentId());
        a.setStudentName(s.displayName()); a.setReceiverId(receiver); a.setType(type); a.setBasis(basis); a.setCreatedAt(now); return a;
    }
    private void identify(LearningAlert a) {
        try {
            String key = String.join("|", a.getClassId(), a.getStudentId(), a.getReceiverId(), Objects.toString(a.getEnrollmentId(), ""),
                    a.getType(), Objects.toString(a.getAllocationId(), ""), Objects.toString(a.getVersionId(), ""), Objects.toString(a.getNodeId(), ""), a.getBasis().toString());
            a.setId(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8))));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
