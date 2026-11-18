package com.techmap.classes;

import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.List;
import java.util.Objects;

/** Reuses roster enrollment identity so a stale group cannot authorize a rejoined student. */
public final class ClassAllocationAudience {
    private ClassAllocationAudience() {}

    public static boolean includes(MongoTemplate mongo, ClassRoadmapAllocation allocation,
                                   Classroom classroom, String userId) {
        if (allocation == null || classroom == null || userId == null
                || !Objects.equals(allocation.getClassId(), classroom.getId()) || classroom.getStudents() == null) return false;
        Classroom.Student current = classroom.getStudents().stream()
                .filter(student -> Objects.equals(userId, student.userId())).findFirst().orElse(null);
        if (current == null) return false;
        if (allocation.getGroupId() == null) return true;
        ClassGroup group = mongo.findById(allocation.getGroupId(), ClassGroup.class);
        return group != null && Objects.equals(classroom.getId(), group.getClassId()) && group.getMembers() != null
                && group.getMembers().stream().anyMatch(stored -> sameEnrollment(stored, current));
    }

    public static List<Classroom.Student> recipients(MongoTemplate mongo, ClassRoadmapAllocation allocation,
                                                    Classroom classroom) {
        if (allocation == null || classroom == null || classroom.getStudents() == null
                || !Objects.equals(allocation.getClassId(), classroom.getId())) return List.of();
        if (allocation.getGroupId() == null) return List.copyOf(classroom.getStudents());
        ClassGroup group = mongo.findById(allocation.getGroupId(), ClassGroup.class);
        if (group == null || !Objects.equals(classroom.getId(), group.getClassId()) || group.getMembers() == null) return List.of();
        return classroom.getStudents().stream().filter(current -> group.getMembers().stream()
                .anyMatch(stored -> sameEnrollment(stored, current))).toList();
    }

    private static boolean sameEnrollment(Classroom.Student stored, Classroom.Student current) {
        if (!Objects.equals(stored.userId(), current.userId())) return false;
        return stored.enrollmentId() != null ? stored.enrollmentId().equals(current.enrollmentId())
                : current.enrollmentId() == null && Objects.equals(stored.joinedAt(), current.joinedAt());
    }
}
