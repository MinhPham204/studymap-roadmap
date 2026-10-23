package com.techmap.classes;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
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
@RequiredArgsConstructor
public class ClassService {
    private final MongoTemplate mongo;

    public ClassResponse create(SaveRequest request, String userId) {
        validate(request);
        Classroom classroom = new Classroom();
        classroom.setId(UUID.randomUUID().toString());
        classroom.setName(request.name().trim());
        classroom.setDescription(description(request));
        classroom.setOwnerId(userId);
        classroom.setJoinCode(UUID.randomUUID().toString());
        classroom.setCreatedAt(Instant.now());
        classroom.setUpdatedAt(classroom.getCreatedAt());
        return response(mongo.insert(classroom), userId, true);
    }

    public List<ClassResponse> list(String userId) {
        Criteria access = new Criteria().orOperator(Criteria.where("ownerId").is(userId),
                Criteria.where("students.userId").is(userId));
        return mongo.find(Query.query(access).with(Sort.by(Sort.Direction.DESC, "createdAt")), Classroom.class)
                .stream().map(c -> response(c, userId, false)).toList();
    }

    public ClassResponse detail(String classId, String userId) {
        Classroom classroom = requireClass(classId);
        if (!classroom.getOwnerId().equals(userId) && !isMember(classroom, userId)) {
            throw new AppException(ErrorCode.FORBIDDEN);
        }
        return response(classroom, userId, true);
    }

    public ClassResponse edit(String classId, SaveRequest request, String userId) {
        validate(request);
        requireOwner(classId, userId);
        Classroom updated = mongo.findAndModify(ownerQuery(classId, userId),
                new Update().set("name", request.name().trim()).set("description", description(request))
                        .set("updatedAt", Instant.now()),
                FindAndModifyOptions.options().returnNew(true), Classroom.class);
        if (updated == null) throw new AppException(ErrorCode.FORBIDDEN);
        return response(updated, userId, true);
    }

    public InvitationResponse preview(String code, String userId) {
        Classroom classroom = byCode(code);
        return new InvitationResponse(classroom.getName(), classroom.getDescription(), isMember(classroom, userId));
    }

    public ClassResponse join(String code, String userId, String displayName) {
        Classroom classroom = byCode(code);
        if (classroom.getOwnerId().equals(userId)) throw new AppException(ErrorCode.FORBIDDEN);
        Query query = Query.query(Criteria.where("_id").is(classroom.getId())
                .and("joinCode").is(classroom.getJoinCode()).and("students.userId").ne(userId));
        mongo.updateFirst(query, new Update().push("students",
                new Classroom.Student(userId, displayName, Instant.now())).set("updatedAt", Instant.now()), Classroom.class);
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
        boolean owner = c.getOwnerId().equals(userId);
        return new ClassResponse(c.getId(), c.getName(), c.getDescription(), c.getOwnerId(), owner,
                c.getStudents().size(), owner ? c.getJoinCode() : null, c.getCreatedAt(), c.getUpdatedAt(),
                detail ? List.copyOf(c.getStudents()) : null);
    }

    private void validate(SaveRequest request) {
        if (request == null || request.name() == null || request.name().isBlank() || request.name().length() > 200
                || (request.description() != null && request.description().length() > 2000)) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
    }

    private String description(SaveRequest request) {
        return request.description() == null ? "" : request.description().trim();
    }
}
