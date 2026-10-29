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

    public List<AnnouncementResponse> list(String classId, String userId) {
        var classroom = classes.detail(classId, userId);
        return mongo.find(Query.query(Criteria.where("classId").is(classId))
                        .with(Sort.by(Sort.Direction.DESC, "createdAt", "_id")), ClassAnnouncement.class).stream()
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
        candidate.setCreatedAt(Instant.now());
        candidate.setRecipients(audience(classroom, request.groupId()));
        var saved = mongo.findById(candidate.getId(), ClassAnnouncement.class);
        if (saved == null) {
            try { saved = mongo.insert(candidate); }
            catch (DuplicateKeyException concurrentRetry) { saved = mongo.findById(candidate.getId(), ClassAnnouncement.class); }
        }
        if (saved == null || !saved.getTitle().equals(candidate.getTitle()) || !saved.getBody().equals(candidate.getBody())
                || !Objects.equals(saved.getGroupId(), candidate.getGroupId())) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        return dispatch(saved, classroom);
    }

    public AnnouncementResponse retry(String classId, String announcementId, String userId) {
        var classroom = owner(classId, userId);
        var announcement = mongo.findOne(Query.query(Criteria.where("_id").is(announcementId).and("classId").is(classId)), ClassAnnouncement.class);
        if (announcement == null) throw new AppException(ErrorCode.CLASS_ANNOUNCEMENT_NOT_FOUND);
        return dispatch(announcement, classroom);
    }

    public void allocationNotice(ClassAllocation a, ClassAllocation.Notice notice, String ownerId) {
        var classroom = owner(a.getClassId(), ownerId);
        var candidate = new ClassAnnouncement();
        candidate.setId(notice.eventId()); candidate.setClassId(a.getClassId()); candidate.setGroupId(a.getGroupId());
        candidate.setAllocationId(a.getId()); candidate.setTitle(notice.title()); candidate.setBody(notice.body());
        candidate.setCreatedAt(notice.createdAt()); candidate.setRecipients(notice.recipients());
        var saved = mongo.findById(candidate.getId(), ClassAnnouncement.class);
        if (saved == null) {
            try { saved = mongo.insert(candidate); }
            catch (DuplicateKeyException retry) { saved = mongo.findById(candidate.getId(), ClassAnnouncement.class); }
        }
        if (saved != null) dispatch(saved, classroom);
    }

    private AnnouncementResponse dispatch(ClassAnnouncement announcement, ClassDtos.ClassResponse classroom) {
        for (var recipient : eligible(announcement, classroom)) {
            if (announcement.getSentUserIds().contains(recipient.userId())) continue;
            try {
                // Notifications contain no private announcement text; the class API rechecks access.
                publisher.publish(NotificationEventMessage.builder().templateKey("CLASS_ANNOUNCEMENT")
                        .originService("roadmap-service").receiverUserId(recipient.userId())
                        .referenceType(announcement.getAllocationId() == null ? "CLASS" : "CLASS_ALLOCATION")
                        .referenceId(announcement.getAllocationId() == null ? classroom.classId()
                                : classroom.classId() + ":" + announcement.getAllocationId())
                        .metadata(Map.of("eventId", announcement.getId() + ":" + recipient.userId())).build());
            } catch (RuntimeException unavailable) {
                log.warn("Class announcement notification pending: announcementId={}", announcement.getId());
                continue;
            }
            mongo.updateFirst(Query.query(Criteria.where("_id").is(announcement.getId())),
                    new Update().addToSet("sentUserIds", recipient.userId()), ClassAnnouncement.class);
        }
        return response(mongo.findById(announcement.getId(), ClassAnnouncement.class), classroom);
    }

    private ClassDtos.ClassResponse owner(String classId, String userId) {
        var classroom = classes.detail(classId, userId);
        if (!classroom.owner()) throw new AppException(ErrorCode.FORBIDDEN);
        return classroom;
    }

    private List<Classroom.Student> audience(ClassDtos.ClassResponse classroom, String groupId) {
        if (groupId == null) return classroom.students();
        return groups.list(classroom.classId(), classroom.ownerId()).stream().filter(g -> g.groupId().equals(groupId))
                .findFirst().orElseThrow(() -> new AppException(ErrorCode.CLASS_GROUP_NOT_FOUND)).members();
    }

    private List<Classroom.Student> eligible(ClassAnnouncement announcement, ClassDtos.ClassResponse classroom) {
        List<Classroom.Student> current;
        try { current = audience(classroom, announcement.getGroupId()); }
        catch (AppException deletedGroup) {
            if (deletedGroup.getErrorCode() == ErrorCode.CLASS_GROUP_NOT_FOUND) return List.of();
            throw deletedGroup;
        }
        return current.stream().filter(s -> announcement.getRecipients().stream().anyMatch(old -> old.userId().equals(s.userId())
                && (old.enrollmentId() != null ? old.enrollmentId().equals(s.enrollmentId()) :
                s.enrollmentId() == null && old.joinedAt().equals(s.joinedAt())))).toList();
    }

    private AnnouncementResponse response(ClassAnnouncement a, ClassDtos.ClassResponse classroom) {
        Integer pending = classroom.owner() ? (int) eligible(a, classroom).stream()
                .filter(s -> !a.getSentUserIds().contains(s.userId())).count() : null;
        return new AnnouncementResponse(a.getId(), a.getClassId(), a.getGroupId(), a.getTitle(), a.getBody(), a.getCreatedAt(), pending, a.getAllocationId());
    }
}
