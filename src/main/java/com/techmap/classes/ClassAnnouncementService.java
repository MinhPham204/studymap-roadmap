package com.techmap.classes;

import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import static com.techmap.classes.ClassAnnouncementDtos.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class ClassAnnouncementService {
    private final MongoTemplate mongo;
    private final ClassService classes;
    private final ClassGroupService groups;
    private final NotificationStreamPublisher publisher;

    public AnnouncementPage page(String classId, String filter, String groupId, int limit, String cursor, String userId) {
        var classroom = classes.detail(classId, userId);
        if (limit < 1 || limit > 50 || !List.of("ALL", "WHOLE_CLASS", "GROUP").contains(filter)
                || (filter.equals("GROUP") && (groupId == null || groupId.isBlank() || groupId.length() > 100))
                || (!filter.equals("GROUP") && groupId != null)) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var position = ClassAnnouncementPaging.decode(fingerprint(classId, filter, groupId), cursor);
        var availableGroups = mongo.find(Query.query(Criteria.where("classId").is(classId)), ClassGroup.class);
        var groupMap = availableGroups.stream().collect(java.util.stream.Collectors.toMap(ClassGroup::getId, g -> g));
        var found = new java.util.ArrayList<ClassAnnouncement>();
        // Separate pin buckets normalize absent legacy pinned=false without Mongo type-order surprises.
        for (boolean pinned : new boolean[]{true, false}) {
            var scan = position;
            while (found.size() <= limit) {
                var criteria = new java.util.ArrayList<Criteria>();
                criteria.add(Criteria.where("classId").is(classId).and("deletedAt").is(null));
                criteria.add(pinned ? Criteria.where("pinned").is(true) : Criteria.where("pinned").ne(true));
                criteria.add(ClassAnnouncementPaging.after(scan, pinned));
                if (filter.equals("WHOLE_CLASS")) criteria.add(Criteria.where("groupId").is(null));
                if (filter.equals("GROUP")) criteria.add(Criteria.where("groupId").is(groupId));
                var chunk = mongo.find(Query.query(new Criteria().andOperator(criteria.toArray(Criteria[]::new)))
                        .with(Sort.by(Sort.Direction.DESC, "createdAt", "_id")).limit(100), ClassAnnouncement.class);
                for (var a : chunk) {
                    var current = a.getGroupId() == null ? classroom.students()
                            : groupMap.containsKey(a.getGroupId()) ? classroom.students().stream()
                                .filter(s -> groupMap.get(a.getGroupId()).getMembers().stream().anyMatch(old -> sameEnrollment(old, s))).toList()
                                : List.<Classroom.Student>of();
                    boolean allowed = classroom.owner() || current.stream().anyMatch(s -> s.userId().equals(userId)
                            && a.getRecipients().stream().anyMatch(old -> sameEnrollment(old, s)));
                    if (allowed) found.add(a);
                    if (found.size() > limit) break;
                }
                if (found.size() > limit || chunk.size() < 100) break;
                var last = chunk.getLast();
                scan = new ClassAnnouncementPaging.Position(pinned, last.getCreatedAt(), last.getId());
            }
            if (found.size() > limit) break;
        }
        boolean more = found.size() > limit;
        var visible = found.subList(0, Math.min(limit, found.size()));
        var profile = classroom.teacherProfile() == null ? new ClassDtos.TeacherProfile("Teacher", null) : classroom.teacherProfile();
        var items = visible.stream().map(a -> {
            var r = response(a, classroom);
            var audience = new Audience(a.getGroupId() == null ? "WHOLE_CLASS" : "GROUP", a.getGroupId(),
                    a.getGroupId() == null ? "Whole class" : groupMap.containsKey(a.getGroupId()) ? groupMap.get(a.getGroupId()).getName() : "Group unavailable");
            return new AnnouncementResponse(r.announcementId(), r.classId(), r.groupId(), r.title(), r.body(), r.createdAt(),
                    r.pendingNotifications(), r.revision(), r.pinned(), r.updatedAt(), r.bodyFormat(), r.bodySource(), profile, audience);
        }).toList();
        return new AnnouncementPage(items, more ? ClassAnnouncementPaging.encode(fingerprint(classId, filter, groupId), visible.getLast()) : null);
    }

    private boolean sameEnrollment(Classroom.Student old, Classroom.Student current) {
        return old.userId().equals(current.userId()) && (old.enrollmentId() != null
                ? old.enrollmentId().equals(current.enrollmentId()) : current.enrollmentId() == null
                    && old.joinedAt() != null && old.joinedAt().equals(current.joinedAt()));
    }

    public List<AnnouncementResponse> list(String classId, String userId) {
        var classroom = classes.detail(classId, userId);
        return mongo.find(Query.query(Criteria.where("classId").is(classId).and("deletedAt").is(null))
                        .with(Sort.by(Sort.Direction.DESC, "pinned", "createdAt", "_id")), ClassAnnouncement.class).stream()
                .filter(a -> classroom.owner() || eligible(a, classroom).stream().anyMatch(s -> s.userId().equals(userId)))
                .map(a -> response(a, classroom)).toList();
    }

    public AnnouncementResponse create(String classId, CreateAnnouncementRequest request, String userId) {
        var classroom = owner(classId, userId);
        if (request == null || request.requestId() == null || !request.requestId().matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                || request.title() == null || request.title().isBlank() || request.title().length() > 200
                || request.body() == null || request.body().isBlank() || request.body().length() > 5000
                || (request.groupId() != null && (request.groupId().isBlank() || request.groupId().length() > 100))) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        var candidate = new ClassAnnouncement();
        candidate.setId(classId + ":" + request.requestId().toLowerCase(java.util.Locale.ROOT));
        candidate.setClassId(classId);
        candidate.setGroupId(request.groupId());
        candidate.setTitle(request.title().trim());
        candidate.setBody(request.body().trim());
        ClassAnnouncementContent.validate(request.body(), request.bodyFormat());
        candidate.setBodyFormat(ClassAnnouncementContent.format(request.bodyFormat()));
        candidate.setCreatedAt(Instant.now());
        candidate.setRevision(0L);
        candidate.setCreateFingerprint(createFingerprint(candidate));
        candidate.setRecipients(audience(classroom, request.groupId()));
        candidate.setAuditEvents(List.of(ClassAuditEvent.of(classId, userId, "ANNOUNCEMENT_CREATED", candidate.getId(), 0,
                List.of("title", "body", "bodyFormat", "groupId"))));
        candidate.setDeliveries(deliveries(candidate, 0));
        candidate.setDeliveryPending(!candidate.getDeliveries().isEmpty());
        var saved = mongo.findById(candidate.getId(), ClassAnnouncement.class);
        if (saved == null) {
            try { saved = mongo.insert(candidate); }
            catch (DuplicateKeyException concurrentRetry) { saved = mongo.findById(candidate.getId(), ClassAnnouncement.class); }
        }
        if (saved == null || !Objects.equals(createFingerprint(saved), candidate.getCreateFingerprint())) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        if (saved.getDeletedAt() != null) throw new AppException(ErrorCode.CLASS_ANNOUNCEMENT_NOT_FOUND);
        return dispatch(saved, classroom, 0L);
    }

    public AnnouncementResponse retry(String classId, String announcementId, String userId) {
        var classroom = owner(classId, userId);
        var announcement = mongo.findOne(Query.query(Criteria.where("_id").is(announcementId).and("classId").is(classId)), ClassAnnouncement.class);
        if (announcement == null || announcement.getDeletedAt() != null) throw new AppException(ErrorCode.CLASS_ANNOUNCEMENT_NOT_FOUND);
        return dispatch(announcement, classroom);
    }

    private AnnouncementResponse dispatch(ClassAnnouncement announcement, ClassDtos.ClassResponse classroom) {
        return dispatch(announcement, classroom, null);
    }
    private AnnouncementResponse dispatch(ClassAnnouncement announcement, ClassDtos.ClassResponse classroom, Long targetRevision) {
        for (var job : pending(announcement, classroom)) {
            if (targetRevision != null && job.revision() != targetRevision) continue;
            var current = mongo.findById(announcement.getId(), ClassAnnouncement.class);
            if (current == null || current.getDeletedAt() != null) break;
            // A fresh roster is required at each attempt, including after a process restart.
            var roster = classes.roster(classroom.classId(), classroom.ownerId());
            if (pending(current, roster).stream().noneMatch(d -> d.eventId().equals(job.eventId()))) continue;
            try {
                // Notifications contain no private announcement text; the class API rechecks access.
                publisher.publish(NotificationEventMessage.builder().templateKey("CLASS_ANNOUNCEMENT")
                        .originService("roadmap-service").receiverUserId(job.userId())
                        .referenceType("CLASS").referenceId(classroom.classId())
                        .metadata(Map.of("eventId", job.eventId())).build());
            } catch (RuntimeException unavailable) {
                log.warn("Class announcement notification pending: announcementId={}", announcement.getId());
                continue;
            }
            var ack = new Update().addToSet("deliveredEventIds", job.eventId());
            if (job.revision() == 0) ack.addToSet("sentUserIds", job.userId());
            mongo.updateFirst(Query.query(Criteria.where("_id").is(announcement.getId())), ack, ClassAnnouncement.class);
        }
        var latest = mongo.findById(announcement.getId(), ClassAnnouncement.class);
        var roster = classes.roster(classroom.classId(), classroom.ownerId());
        if (pending(latest, roster).isEmpty()) mongo.updateFirst(Query.query(Criteria.where("_id").is(latest.getId())
                .and("revision").is(latest.getRevision())), new Update().set("deliveryPending", false), ClassAnnouncement.class);
        return response(latest, roster);
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString = "${classes.announcements.retry-delay-ms:15000}")
    public void dispatchPending() {
        var jobs = mongo.find(Query.query(Criteria.where("deliveryPending").is(true).and("deletedAt").is(null))
                .with(Sort.by("deliveryAttemptAt", "createdAt", "_id")).limit(50), ClassAnnouncement.class);
        for (var a : jobs) {
            try {
                mongo.updateFirst(Query.query(Criteria.where("_id").is(a.getId())), new Update().set("deliveryAttemptAt", Instant.now()), ClassAnnouncement.class);
                var c = mongo.findById(a.getClassId(), Classroom.class);
                if (c != null) dispatch(a, classes.roster(c.getId(), c.getOwnerId()));
            } catch (RuntimeException unavailable) { log.warn("Announcement delivery will be retried: announcementId={}", a.getId()); }
        }
    }

    private ClassDtos.ClassResponse owner(String classId, String userId) {
        var classroom = classes.detail(classId, userId);
        if (!classroom.owner()) throw new AppException(ErrorCode.FORBIDDEN);
        return classroom;
    }

    private List<Classroom.Student> audience(ClassDtos.ClassResponse classroom, String groupId) {
        if (groupId == null) return classroom.students();
        var group = mongo.findOne(Query.query(Criteria.where("_id").is(groupId).and("classId").is(classroom.classId())), ClassGroup.class);
        if (group == null) throw new AppException(ErrorCode.CLASS_GROUP_NOT_FOUND);
        return classroom.students().stream().filter(s -> group.getMembers().stream().anyMatch(old -> sameEnrollment(old, s))).toList();
    }

    private List<Classroom.Student> eligible(ClassAnnouncement announcement, ClassDtos.ClassResponse classroom) {
        List<Classroom.Student> current;
        try { current = audience(classroom, announcement.getGroupId()); }
        catch (AppException deletedGroup) {
            if (deletedGroup.getErrorCode() == ErrorCode.CLASS_GROUP_NOT_FOUND) return List.of();
            throw deletedGroup;
        }
        return current.stream().filter(s -> announcement.getRecipients().stream().anyMatch(old -> sameEnrollment(old, s))).toList();
    }

    private AnnouncementResponse response(ClassAnnouncement a, ClassDtos.ClassResponse classroom) {
        Integer pending = classroom.owner() ? pending(a, classroom).size() : null;
        return new AnnouncementResponse(a.getId(), a.getClassId(), a.getGroupId(), a.getTitle(),
                ClassAnnouncementContent.plain(a.getBody(), a.getBodyFormat()), a.getCreatedAt(), pending,
                revision(a), a.isPinned(), a.getUpdatedAt(), ClassAnnouncementContent.format(a.getBodyFormat()),
                a.getBody(), null, null);
    }

    public AnnouncementResponse edit(String classId, String id, EditAnnouncementRequest request, String userId) {
        if (request == null || request.title() == null || request.title().isBlank() || request.title().length() > 200
                || request.body() == null || request.body().isBlank() || request.body().length() > 5000)
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        ClassAnnouncementContent.validate(request.body(), request.bodyFormat());
        return mutate(classId, id, request.requestId(), request.expectedRevision(), "EDIT",
                request.title().trim(), request.body().trim(), null, request.bodyFormat(), request.notifyStudents(), userId);
    }

    public AnnouncementResponse pin(String classId, String id, PinAnnouncementRequest request, String userId) {
        if (request == null || request.pinned() == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        return mutate(classId, id, request.requestId(), request.expectedRevision(), "PIN", null, null, request.pinned(), null, false, userId);
    }

    public void delete(String classId, String id, String requestId, Long expectedRevision, String userId) {
        mutate(classId, id, requestId, expectedRevision, "DELETE", null, null, null, null, false, userId);
    }

    private AnnouncementResponse mutate(String classId, String id, String requestId, Long expectedRevision,
            String action, String title, String body, Boolean pinned, String bodyFormat, boolean notifyStudents, String userId) {
        var classroom = owner(classId, userId);
        if (requestId == null || !requestId.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                || expectedRevision == null || expectedRevision < 0 || expectedRevision == Long.MAX_VALUE)
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        requestId = requestId.toLowerCase(java.util.Locale.ROOT);
        var query = Query.query(Criteria.where("_id").is(id).and("classId").is(classId));
        var original = mongo.findOne(query, ClassAnnouncement.class);
        if (original == null) throw new AppException(ErrorCode.CLASS_ANNOUNCEMENT_NOT_FOUND);
        String hash = fingerprint(userId, action, expectedRevision, title, body, pinned, ClassAnnouncementContent.format(bodyFormat), notifyStudents);
        var replay = replay(original, requestId, hash);
        if (replay != null) {
            if (original.getDeletedAt() == null && notifyStudents) dispatch(original, classroom, replay.revision());
            return replay;
        }
        if (original.getDeletedAt() != null) throw new AppException(ErrorCode.CLASS_ANNOUNCEMENT_NOT_FOUND);
        if (revision(original) != expectedRevision) throw new AppException(ErrorCode.CLASS_ANNOUNCEMENT_CONFLICT);
        String initialFingerprint = createFingerprint(original);
        var changedFields = new java.util.ArrayList<String>();
        var update = new Update().set("revision", expectedRevision + 1).set("createFingerprint", initialFingerprint);
        switch (action) {
            case "EDIT" -> {
                if (!Objects.equals(original.getTitle(), title)) changedFields.add("title");
                if (!Objects.equals(original.getBody(), body)) changedFields.add("body");
                if (!Objects.equals(ClassAnnouncementContent.format(original.getBodyFormat()), ClassAnnouncementContent.format(bodyFormat))) changedFields.add("bodyFormat");
                original.setTitle(title); original.setBody(body); original.setUpdatedAt(Instant.now());
                update.set("title", title).set("body", body).set("updatedAt", original.getUpdatedAt());
                original.setBodyFormat(ClassAnnouncementContent.format(bodyFormat));
                update.set("bodyFormat", original.getBodyFormat());
            }
            case "PIN" -> { if (original.isPinned() != pinned) changedFields.add("pinned"); original.setPinned(pinned); update.set("pinned", pinned); }
            case "DELETE" -> { changedFields.add("deletedAt"); original.setDeletedAt(Instant.now()); update.set("deletedAt", original.getDeletedAt()).set("deliveryPending", false); }
            default -> throw new IllegalArgumentException("Unknown announcement mutation");
        }
        original.setRevision(expectedRevision + 1);
        if (notifyStudents) {
            var jobs = new java.util.ArrayList<>(allDeliveries(original));
            jobs.addAll(deliveries(original, expectedRevision + 1));
            original.setDeliveries(jobs);
            update.set("deliveries", jobs);
            update.set("deliveryPending", true);
        }
        var result = response(original, classroom);
        update.push("mutations", new ClassAnnouncement.MutationReceipt(requestId, hash, result));
        String auditAction = action.equals("EDIT") ? "ANNOUNCEMENT_EDITED" : action.equals("DELETE") ? "ANNOUNCEMENT_DELETED"
                : pinned ? "ANNOUNCEMENT_PINNED" : "ANNOUNCEMENT_UNPINNED";
        update.push("auditEvents", ClassAuditEvent.of(classId, userId, auditAction, id, expectedRevision + 1, changedFields));
        var revisionCriteria = expectedRevision == 0
                ? new Criteria().orOperator(Criteria.where("revision").is(0L), Criteria.where("revision").is(null))
                : Criteria.where("revision").is(expectedRevision);
        query.addCriteria(new Criteria().andOperator(revisionCriteria, Criteria.where("deletedAt").is(null)));
        var saved = mongo.findAndModify(query, update, FindAndModifyOptions.options().returnNew(true), ClassAnnouncement.class);
        if (saved != null) {
            if (notifyStudents) return dispatch(saved, classroom, result.revision());
            return result;
        }
        var latest = mongo.findOne(Query.query(Criteria.where("_id").is(id).and("classId").is(classId)), ClassAnnouncement.class);
        if (latest != null) {
            replay = replay(latest, requestId, hash);
            if (replay != null) return replay;
        }
        throw new AppException(ErrorCode.CLASS_ANNOUNCEMENT_CONFLICT);
    }

    private AnnouncementResponse replay(ClassAnnouncement announcement, String requestId, String hash) {
        for (var receipt : announcement.getMutations()) {
            if (!receipt.requestId().equals(requestId)) continue;
            if (!receipt.fingerprint().equals(hash)) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
            return receipt.result();
        }
        return null;
    }

    private long revision(ClassAnnouncement announcement) { return announcement.getRevision() == null ? 0 : announcement.getRevision(); }
    private String createFingerprint(ClassAnnouncement announcement) {
        return announcement.getCreateFingerprint() == null
                ? (ClassAnnouncementContent.format(announcement.getBodyFormat()).equals("PLAIN_TEXT")
                    ? fingerprint(announcement.getTitle(), announcement.getBody(), announcement.getGroupId())
                    : fingerprint(announcement.getTitle(), announcement.getBody(), announcement.getGroupId(), announcement.getBodyFormat()))
                : announcement.getCreateFingerprint();
    }
    private List<ClassAnnouncement.Delivery> deliveries(ClassAnnouncement a, long revision) {
        return a.getRecipients().stream().map(s -> new ClassAnnouncement.Delivery(
                "v2:" + fingerprint(a.getId(), revision, s.userId(), s.enrollmentId(), s.joinedAt()),
                revision, s.userId(), s.enrollmentId(), s.joinedAt())).toList();
    }
    private List<ClassAnnouncement.Delivery> allDeliveries(ClassAnnouncement a) {
        if (a.getDeliveries() != null) return a.getDeliveries();
        // Preserve the event identity already used by the legacy consumer.
        return a.getRecipients().stream().map(s -> new ClassAnnouncement.Delivery(
                a.getId() + ":" + s.userId(), 0, s.userId(), s.enrollmentId(), s.joinedAt())).toList();
    }
    private List<ClassAnnouncement.Delivery> pending(ClassAnnouncement a, ClassDtos.ClassResponse classroom) {
        if (a.getDeletedAt() != null) return List.of();
        var allowed = eligible(a, classroom);
        return allDeliveries(a).stream().filter(d -> !a.getDeliveredEventIds().contains(d.eventId()))
                .filter(d -> !(d.revision() == 0 && a.getSentUserIds().contains(d.userId())))
                .filter(d -> allowed.stream().anyMatch(s -> s.userId().equals(d.userId())
                        && Objects.equals(s.enrollmentId(), d.enrollmentId()) && Objects.equals(s.joinedAt(), d.joinedAt())))
                .toList();
    }
    private String fingerprint(Object... parts) {
        // Length prefixes preserve nulls and field boundaries without storing duplicate private text.
        var canonical = new StringBuilder();
        for (Object part : parts) {
            String value = part == null ? null : part.toString();
            canonical.append(value == null ? -1 : value.length()).append(':');
            if (value != null) canonical.append(value);
        }
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
