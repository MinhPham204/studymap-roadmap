package com.techmap.classes;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class ClassDtos {
    private ClassDtos() {}

    public record SaveRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 2000) String description, @Size(max = 100) String academicTerm,
            String requestId, Long expectedRevision, String bannerId, String classColor) {
        public SaveRequest(String name, String description, String academicTerm, String requestId, Long expectedRevision, String bannerId) {
            this(name, description, academicTerm, requestId, expectedRevision, bannerId, null);
        }
        public SaveRequest(String name, String description, String academicTerm, String requestId, Long expectedRevision) {
            this(name, description, academicTerm, requestId, expectedRevision, null, null);
        }
        public SaveRequest(String name, String description) { this(name, description, null, null, null, null, null); }
        public SaveRequest(String name, String description, String academicTerm) { this(name, description, academicTerm, null, null, null, null); }
    }
    public record RevisionRequest(String requestId, Long expectedRevision) {}
    public record EnrollmentRequest(String requestId, Long expectedRevision, Boolean enrollmentOpen) {}
    public record StudentLeaderboardRequest(String requestId, Long expectedRevision, Boolean enabled) {}

    public record JoinRequest(@NotBlank @Size(max = 100) String code) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ClassResponse(String classId, String name, String description, String ownerId,
                                boolean owner, int studentCount, String joinCode,
                                Instant createdAt, Instant updatedAt, List<Classroom.Student> students, TeacherProfile teacherProfile,
                                String academicTerm, boolean enrollmentOpen, long settingsRevision, Instant joinedAt, String bannerId,
                                java.util.Map<String, TeacherProfile> studentProfiles, String classColor,
                                boolean studentLeaderboardEnabled) {
        public ClassResponse(String classId, String name, String description, String ownerId, boolean owner, int studentCount,
                String joinCode, Instant createdAt, Instant updatedAt, List<Classroom.Student> students, TeacherProfile teacherProfile,
                String academicTerm, boolean enrollmentOpen, long settingsRevision, Instant joinedAt, String bannerId,
                java.util.Map<String, TeacherProfile> studentProfiles) {
            this(classId, name, description, ownerId, owner, studentCount, joinCode, createdAt, updatedAt,
                    students, teacherProfile, academicTerm, enrollmentOpen, settingsRevision, joinedAt, bannerId, studentProfiles, null, false);
        }
        public ClassResponse(String classId, String name, String description, String ownerId, boolean owner, int studentCount,
                String joinCode, Instant createdAt, Instant updatedAt, List<Classroom.Student> students, TeacherProfile teacherProfile,
                String academicTerm, boolean enrollmentOpen, long settingsRevision, Instant joinedAt, String bannerId,
                java.util.Map<String, TeacherProfile> studentProfiles, String classColor) {
            this(classId, name, description, ownerId, owner, studentCount, joinCode, createdAt, updatedAt,
                    students, teacherProfile, academicTerm, enrollmentOpen, settingsRevision, joinedAt, bannerId, studentProfiles, classColor, false);
        }
        public ClassResponse(String classId, String name, String description, String ownerId, boolean owner, int studentCount,
                String joinCode, Instant createdAt, Instant updatedAt, List<Classroom.Student> students, TeacherProfile teacherProfile,
                String academicTerm, boolean enrollmentOpen, long settingsRevision, Instant joinedAt, String bannerId) {
            this(classId, name, description, ownerId, owner, studentCount, joinCode, createdAt, updatedAt,
                    students, teacherProfile, academicTerm, enrollmentOpen, settingsRevision, joinedAt, bannerId, null, null, false);
        }
        public ClassResponse(String classId, String name, String description, String ownerId, boolean owner, int studentCount,
                String joinCode, Instant createdAt, Instant updatedAt, List<Classroom.Student> students, TeacherProfile teacherProfile,
                String academicTerm, boolean enrollmentOpen, long settingsRevision, Instant joinedAt) {
            this(classId, name, description, ownerId, owner, studentCount, joinCode, createdAt, updatedAt,
                    students, teacherProfile, academicTerm, enrollmentOpen, settingsRevision, joinedAt, null);
        }
        public ClassResponse(String classId, String name, String description, String ownerId, boolean owner, int studentCount,
                String joinCode, Instant createdAt, Instant updatedAt, List<Classroom.Student> students, TeacherProfile teacherProfile) {
            this(classId, name, description, ownerId, owner, studentCount, joinCode, createdAt, updatedAt, students, teacherProfile, null, true, 0, null);
        }
    }

    public record TeacherProfile(String displayName, String avatarUrl) {}

    public record InvitationResponse(String name, String description, boolean joined) {}
}
