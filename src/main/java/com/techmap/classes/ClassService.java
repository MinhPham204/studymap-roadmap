package com.techmap.classes;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static com.techmap.classes.ClassDtos.*;

@Service
@Slf4j
@RequiredArgsConstructor
public class ClassService {
    private static final java.util.Set<String> CLASS_COLORS = java.util.Set.of("blue", "violet", "teal", "amber", "rose", "slate");
    private final MongoTemplate mongo;
    private final IProfileGrpcClient profiles;

    public ClassResponse create(SaveRequest request, String userId) {
        validate(request);
        Classroom classroom = new Classroom();
        classroom.setId(UUID.randomUUID().toString());
        classroom.setName(request.name().trim());
        classroom.setDescription(description(request));
        classroom.setAcademicTerm(term(request.academicTerm()));
        classroom.setBannerId(request.bannerId());
        classroom.setClassColor(normalizedClassColor(request.classColor()) == null ? "blue" : normalizedClassColor(request.classColor()));
        classroom.setEnrollmentOpen(true);
        classroom.setSettingsRevision(0L);
        classroom.setOwnerId(userId);
        classroom.setJoinCode(UUID.randomUUID().toString());
        classroom.setCreatedAt(Instant.now());
        classroom.setUpdatedAt(classroom.getCreatedAt());
        return response(mongo.insert(classroom), userId, true);
    }

    public List<ClassResponse> list(String userId) {
        Criteria access = new Criteria().orOperator(Criteria.where("ownerId").is(userId),
                Criteria.where("students.userId").is(userId));
        var classes = mongo.find(Query.query(access).with(Sort.by(Sort.Direction.DESC, "createdAt")), Classroom.class);
        if (classes.isEmpty()) return List.of();
        var owners = classes.stream().map(Classroom::getOwnerId).distinct().toList();
        java.util.Map<String, com.memap.grpc.profile.UserProfileData> directory;
        try {
            directory = profiles.getUserProfiles(owners);
        } catch (RuntimeException exception) {
            log.warn("Unable to load class teacher profiles", exception);
            directory = java.util.Map.of();
        }
        var results = directory;
        return classes.stream().map(c -> {
            var profile = results.get(c.getOwnerId());
            return response(c, userId, false, profile == null ? null
                    : new TeacherProfile(profile.getDisplayName(), profile.getAvatarUrl()));
        }).toList();
    }

    public ClassResponse detail(String classId, String userId) {
        Classroom classroom = accessibleClass(classId, userId);
        boolean owner = java.util.Objects.equals(classroom.getOwnerId(), userId);
        TeacherProfile teacher = null;
        var studentProfiles = new java.util.HashMap<String, TeacherProfile>();
        try {
            var ids = new java.util.LinkedHashSet<String>();
            ids.add(classroom.getOwnerId());
            if (owner) classroom.getStudents().forEach(student -> ids.add(student.userId()));
            var directory = profiles.getUserProfiles(List.copyOf(ids));
            var profile = directory == null ? null : directory.get(classroom.getOwnerId());
            if (profile != null) teacher = new TeacherProfile(profile.getDisplayName(), profile.getAvatarUrl());
            if (owner && directory != null) for (var student : classroom.getStudents()) {
                var studentProfile = directory.get(student.userId());
                if (studentProfile != null) studentProfiles.put(student.userId(),
                        new TeacherProfile(studentProfile.getDisplayName(), studentProfile.getAvatarUrl()));
            }
        } catch (RuntimeException unavailable) { log.warn("Unable to load classroom profiles"); }
        return response(classroom, userId, true, teacher, java.util.Map.copyOf(studentProfiles));
    }

    ClassResponse roster(String classId, String userId) { return response(accessibleClass(classId, userId), userId, true); }
    private Classroom accessibleClass(String classId, String userId) {
        var classroom = requireClass(classId);
        if (!classroom.getOwnerId().equals(userId) && !isMember(classroom, userId)) throw new AppException(ErrorCode.FORBIDDEN);
        return classroom;
    }

    public ClassResponse edit(String classId, SaveRequest request, String userId) {
        validate(request);
        String classColor = normalizedClassColor(request.classColor());
        return settingsMutation(classId, userId, request.requestId(), request.expectedRevision(), "CLASS_DETAILS_UPDATED",
                ClassMutationIdentity.fingerprint(request.name().trim(), description(request), request.academicTerm(), classColor), c -> {
                    c.setName(request.name().trim()); c.setDescription(description(request));
                    if (request.academicTerm() != null) c.setAcademicTerm(term(request.academicTerm()));
                    if (classColor != null) c.setClassColor(classColor);
                });
    }

    public ClassResponse rotateInvitation(String classId, RevisionRequest request, String userId) {
        if (request == null || request.requestId() == null || request.expectedRevision() == null)
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        String code = UUID.randomUUID().toString();
        return settingsMutation(classId, userId, request.requestId(), request.expectedRevision(), "INVITATION_ROTATED", "rotate",
                c -> c.setJoinCode(code));
    }

    public ClassResponse enrollment(String classId, EnrollmentRequest request, String userId) {
        if (request == null || request.requestId() == null || request.expectedRevision() == null || request.enrollmentOpen() == null)
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        return settingsMutation(classId, userId, request.requestId(), request.expectedRevision(), "ENROLLMENT_CHANGED",
                request.enrollmentOpen().toString(), c -> c.setEnrollmentOpen(request.enrollmentOpen()));
    }

    public ClassResponse studentLeaderboard(String classId, StudentLeaderboardRequest request, String userId) {
        if (request == null || request.requestId() == null || request.expectedRevision() == null || request.enabled() == null)
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        return settingsMutation(classId, userId, request.requestId(), request.expectedRevision(), "STUDENT_LEADERBOARD_CHANGED",
                request.enabled().toString(), c -> c.setStudentLeaderboardEnabled(request.enabled()));
    }

    private ClassResponse settingsMutation(String classId, String userId, String requestId, Long expectedRevision,
            String action, String payloadHash, java.util.function.Consumer<Classroom> apply) {
        requireOwner(classId, userId);
        boolean legacy = requestId == null && expectedRevision == null;
        if (!legacy && (expectedRevision == null || expectedRevision < 0 || expectedRevision == Long.MAX_VALUE))
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        String identity = legacy ? UUID.randomUUID().toString() : ClassMutationIdentity.requestId(requestId);
        String hash = ClassMutationIdentity.fingerprint(classId, userId, action, payloadHash, expectedRevision);
        for (int attempt = 0; attempt < (legacy ? 64 : 2); attempt++) {
            Classroom c = requireClass(classId);
            if (!c.getOwnerId().equals(userId)) throw new AppException(ErrorCode.FORBIDDEN);
            for (var receipt : c.getSettingsReceipts()) if (receipt.requestId().equals(identity)) {
                if (!receipt.fingerprint().equals(hash)) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
                restore(c, receipt.result()); return response(c, userId, true);
            }
            long revision = c.getSettingsRevision() == null ? 0 : c.getSettingsRevision();
            if ((!legacy && revision != expectedRevision) || revision == Long.MAX_VALUE)
                throw new AppException(ErrorCode.CLASS_SETTINGS_CONFLICT);
            var before = snapshot(c);
            apply.accept(c); c.setSettingsRevision(revision + 1); c.setUpdatedAt(Instant.now());
            var fields = new java.util.ArrayList<String>();
            if (!java.util.Objects.equals(before.name(), c.getName())) fields.add("name");
            if (!java.util.Objects.equals(before.description(), c.getDescription())) fields.add("description");
            if (!java.util.Objects.equals(before.academicTerm(), c.getAcademicTerm())) fields.add("academicTerm");
            if (!java.util.Objects.equals(before.classColor(), c.getClassColor())) fields.add("classColor");
            if (before.studentLeaderboardEnabled() != Boolean.TRUE.equals(c.getStudentLeaderboardEnabled())) fields.add("studentLeaderboardEnabled");
            if (!java.util.Objects.equals(before.joinCode(), c.getJoinCode())) fields.add("joinCode");
            if (before.enrollmentOpen() != !Boolean.FALSE.equals(c.getEnrollmentOpen())) fields.add("enrollmentOpen");
            var update = new Update().set("name", c.getName()).set("description", c.getDescription())
                    .set("academicTerm", c.getAcademicTerm()).set("joinCode", c.getJoinCode())
                    .set("classColor", c.getClassColor())
                    .set("studentLeaderboardEnabled", Boolean.TRUE.equals(c.getStudentLeaderboardEnabled()))
                    .set("enrollmentOpen", !Boolean.FALSE.equals(c.getEnrollmentOpen()))
                    .set("settingsRevision", revision + 1).set("updatedAt", c.getUpdatedAt())
                    .push("settingsReceipts", new Classroom.SettingsReceipt(identity, hash, snapshot(c)))
                    .push("auditEvents", ClassAuditEvent.of(classId, userId, action, classId, revision + 1, fields));
            var revisionCriteria = revision == 0 ? new Criteria().orOperator(Criteria.where("settingsRevision").is(0L),
                    Criteria.where("settingsRevision").is(null)) : Criteria.where("settingsRevision").is(revision);
            var query = ownerQuery(classId, userId).addCriteria(revisionCriteria);
            var saved = mongo.findAndModify(query, update, FindAndModifyOptions.options().returnNew(true), Classroom.class);
            if (saved != null) return response(saved, userId, true);
            // A concurrent retry might have committed the same receipt; re-read before reporting conflict.
        }
        throw new AppException(ErrorCode.CLASS_SETTINGS_CONFLICT);
    }

    private Classroom.SettingsSnapshot snapshot(Classroom c) {
        return new Classroom.SettingsSnapshot(c.getName(), c.getDescription(), c.getAcademicTerm(), !Boolean.FALSE.equals(c.getEnrollmentOpen()),
                c.getJoinCode(), c.getSettingsRevision() == null ? 0 : c.getSettingsRevision(), c.getUpdatedAt(), c.getClassColor(),
                Boolean.TRUE.equals(c.getStudentLeaderboardEnabled()));
    }
    private void restore(Classroom c, Classroom.SettingsSnapshot s) {
        c.setName(s.name()); c.setDescription(s.description()); c.setAcademicTerm(s.academicTerm());
        c.setEnrollmentOpen(s.enrollmentOpen()); c.setJoinCode(s.joinCode()); c.setSettingsRevision(s.revision()); c.setUpdatedAt(s.updatedAt());
        if (s.classColor() != null) c.setClassColor(s.classColor());
        c.setStudentLeaderboardEnabled(s.studentLeaderboardEnabled());
    }

    public InvitationResponse preview(String code, String userId) {
        Classroom classroom = byCode(code);
        if (Boolean.FALSE.equals(classroom.getEnrollmentOpen()) && !isMember(classroom, userId))
            throw new AppException(ErrorCode.CLASS_ENROLLMENT_CLOSED);
        return new InvitationResponse(classroom.getName(), classroom.getDescription(), isMember(classroom, userId));
    }

    public ClassResponse join(String code, String userId, String displayName) {
        Classroom classroom = byCode(code);
        if (classroom.getOwnerId().equals(userId)) throw new AppException(ErrorCode.FORBIDDEN);
        if (isMember(classroom, userId)) return detail(classroom.getId(), userId);
        if (Boolean.FALSE.equals(classroom.getEnrollmentOpen())) throw new AppException(ErrorCode.CLASS_ENROLLMENT_CLOSED);
        Query query = Query.query(Criteria.where("_id").is(classroom.getId())
                .and("joinCode").is(classroom.getJoinCode()).and("enrollmentOpen").ne(false).and("students.userId").ne(userId));
        var joined = mongo.updateFirst(query, new Update().push("students",
                new Classroom.Student(userId, displayName, Instant.now())).set("updatedAt", Instant.now()), Classroom.class);
        if (joined.getModifiedCount() == 0) {
            var current = byCode(code);
            if (!isMember(current, userId)) throw new AppException(Boolean.FALSE.equals(current.getEnrollmentOpen())
                    ? ErrorCode.CLASS_ENROLLMENT_CLOSED : ErrorCode.CLASS_SETTINGS_CONFLICT);
        }
        return detail(classroom.getId(), userId);
    }

    public void leave(String classId, String userId) {
        Classroom classroom = requireClass(classId);
        if (classroom.getOwnerId().equals(userId)) throw new AppException(ErrorCode.FORBIDDEN);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(classId).and("students.userId").is(userId)),
                removeStudent(userId), Classroom.class);
    }

    public void remove(String classId, String studentId, String userId) {
        requireOwner(classId, userId);
        mongo.updateFirst(ownerQuery(classId, userId), removeStudent(studentId), Classroom.class);
    }

    private Update removeStudent(String studentId) {
        return new Update().pull("students", new Document("userId", studentId)).set("updatedAt", Instant.now());
    }

    private Query ownerQuery(String classId, String userId) {
        return Query.query(Criteria.where("_id").is(classId).and("ownerId").is(userId));
    }

    private Classroom requireClass(String classId) {
        Classroom classroom = mongo.findById(classId, Classroom.class);
        if (classroom == null) throw new AppException(ErrorCode.CLASS_NOT_FOUND);
        return classroom;
    }

    private void requireOwner(String classId, String userId) {
        if (!requireClass(classId).getOwnerId().equals(userId)) throw new AppException(ErrorCode.FORBIDDEN);
    }

    private Classroom byCode(String code) {
        if (code == null || !code.trim().matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw new AppException(ErrorCode.CLASS_INVITATION_NOT_FOUND);
        }
        Classroom classroom = mongo.findOne(Query.query(Criteria.where("joinCode")
                .is(code.trim().toLowerCase(Locale.ROOT))), Classroom.class);
        if (classroom == null) throw new AppException(ErrorCode.CLASS_INVITATION_NOT_FOUND);
        return classroom;
    }

    private boolean isMember(Classroom classroom, String userId) {
        return classroom.getStudents().stream().anyMatch(s -> s.userId().equals(userId));
    }

    private ClassResponse response(Classroom c, String userId, boolean detail) {
        return response(c, userId, detail, null);
    }

    private ClassResponse response(Classroom c, String userId, boolean detail, TeacherProfile profile) {
        return response(c, userId, detail, profile, null);
    }

    private ClassResponse response(Classroom c, String userId, boolean detail, TeacherProfile profile,
            java.util.Map<String, TeacherProfile> studentProfiles) {
        boolean owner = c.getOwnerId().equals(userId);
        return new ClassResponse(c.getId(), c.getName(), c.getDescription(), c.getOwnerId(), owner,
                c.getStudents().size(), owner ? c.getJoinCode() : null, c.getCreatedAt(), c.getUpdatedAt(),
                detail && owner ? List.copyOf(c.getStudents()) : null, profile, c.getAcademicTerm(), !Boolean.FALSE.equals(c.getEnrollmentOpen()),
                c.getSettingsRevision() == null ? 0 : c.getSettingsRevision(),
                owner ? null : c.getStudents().stream().filter(s -> s.userId().equals(userId)).map(Classroom.Student::joinedAt)
                        .filter(java.util.Objects::nonNull).findFirst().orElse(null), c.getBannerId(), owner ? studentProfiles : null, c.getClassColor(),
                Boolean.TRUE.equals(c.getStudentLeaderboardEnabled()));
    }

    private void validate(SaveRequest request) {
        if (request == null || request.name() == null || request.name().isBlank() || request.name().length() > 200
                || (request.description() != null && request.description().length() > 2000)
                || (request.academicTerm() != null && request.academicTerm().length() > 100)
                || (request.classColor() != null && !CLASS_COLORS.contains(normalizedClassColor(request.classColor())))
                || (request.bannerId() != null && !java.util.Set.of("mathematics", "language-literature",
                    "foreign-languages", "natural-sciences", "history", "geography", "arts-music",
                    "physical-education").contains(request.bannerId()))) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
    }

    private String description(SaveRequest request) {
        return request.description() == null ? "" : request.description().trim();
    }
    private String term(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private String normalizedClassColor(String value) { return value == null ? null : value.trim().toLowerCase(Locale.ROOT); }
}
