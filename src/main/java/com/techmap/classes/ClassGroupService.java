package com.techmap.classes;

import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import static com.techmap.classes.ClassGroupDtos.*;

@Service
@RequiredArgsConstructor
public class ClassGroupService {
    private final MongoTemplate mongo;
    private final ClassService classes;

    public List<GroupResponse> list(String classId, String userId) {
        var classroom = classes.detail(classId, userId);
        return mongo.find(Query.query(Criteria.where("classId").is(classId))
                        .with(Sort.by("createdAt", "_id")), ClassGroup.class).stream()
                .map(g -> response(g, classroom.students()))
                .filter(g -> classroom.owner() || g.members().stream().anyMatch(s -> s.userId().equals(userId)))
                .toList();
    }

    public GroupResponse create(String classId, SaveGroupRequest request, String userId) {
        var classroom = owner(classId, userId);
        var members = validateMembers(request, classroom.students());
        var group = new ClassGroup();
        group.setId(UUID.randomUUID().toString());
        group.setClassId(classId);
        group.setName(request.name().trim());
        group.setMembers(members);
        group.setCreatedAt(Instant.now());
        group.setUpdatedAt(group.getCreatedAt());
        return response(mongo.insert(group), classroom.students());
    }

    public GroupResponse edit(String classId, String groupId, SaveGroupRequest request, String userId) {
        var classroom = owner(classId, userId);
        var members = validateMembers(request, classroom.students());
        var group = mongo.findAndModify(groupQuery(classId, groupId),
                new Update().set("name", request.name().trim()).set("members", members).set("updatedAt", Instant.now()),
                FindAndModifyOptions.options().returnNew(true), ClassGroup.class);
        if (group == null) throw new AppException(ErrorCode.CLASS_GROUP_NOT_FOUND);
        return response(group, classroom.students());
    }

    public void delete(String classId, String groupId, String userId) {
        owner(classId, userId);
        if (mongo.remove(groupQuery(classId, groupId), ClassGroup.class).getDeletedCount() == 0) {
            throw new AppException(ErrorCode.CLASS_GROUP_NOT_FOUND);
        }
    }

    private ClassDtos.ClassResponse owner(String classId, String userId) {
        var classroom = classes.detail(classId, userId);
        if (!classroom.owner()) throw new AppException(ErrorCode.FORBIDDEN);
        return classroom;
    }

    private Query groupQuery(String classId, String groupId) {
        return Query.query(Criteria.where("_id").is(groupId).and("classId").is(classId));
    }

    private List<Classroom.Student> validateMembers(SaveGroupRequest request, List<Classroom.Student> roster) {
        if (request == null || request.name() == null || request.name().isBlank() || request.name().length() > 200
                || request.studentIds() == null || request.studentIds().size() > 1000
                || request.studentIds().stream().anyMatch(id -> id == null || id.isBlank())) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        var ids = new HashSet<>(request.studentIds());
        var members = roster.stream().filter(s -> ids.contains(s.userId())).toList();
        if (members.size() != ids.size()) throw new AppException(ErrorCode.CLASS_GROUP_INVALID_MEMBER);
        return members;
    }

    private GroupResponse response(ClassGroup group, List<Classroom.Student> roster) {
        // A concurrent leave or later re-enrollment cannot revive a stale group membership.
        var members = roster.stream().filter(current -> group.getMembers().stream().anyMatch(stored ->
                stored.userId().equals(current.userId()) && sameEnrollment(stored, current))).toList();
        return new GroupResponse(group.getId(), group.getClassId(), group.getName(), members,
                group.getCreatedAt(), group.getUpdatedAt());
    }

    private boolean sameEnrollment(Classroom.Student stored, Classroom.Student current) {
        if (stored.enrollmentId() != null) return stored.enrollmentId().equals(current.enrollmentId());
        // Existing C1 enrollments did not have an enrollmentId. New joins always do.
        return current.enrollmentId() == null && stored.joinedAt().equals(current.joinedAt());
    }
}
