package com.techmap.classes;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonIgnore;

@Data
@Document("Classroom")
public class Classroom {
    @Id
    private String id;
    private String name;
    private String description;
    private String academicTerm;
    private String bannerId;
    private String classColor;
    private Boolean enrollmentOpen;
    private Boolean studentLeaderboardEnabled;
    private Long settingsRevision;
    private List<SettingsReceipt> settingsReceipts = new ArrayList<>();
    private List<ClassAuditEvent> auditEvents = new ArrayList<>();
    public record SettingsSnapshot(String name, String description, String academicTerm, boolean enrollmentOpen,
                                   String joinCode, long revision, Instant updatedAt, String classColor,
                                   boolean studentLeaderboardEnabled) {
        public SettingsSnapshot(String name, String description, String academicTerm, boolean enrollmentOpen,
                String joinCode, long revision, Instant updatedAt, String classColor) {
            this(name, description, academicTerm, enrollmentOpen, joinCode, revision, updatedAt, classColor, false);
        }
        public SettingsSnapshot(String name, String description, String academicTerm, boolean enrollmentOpen,
                String joinCode, long revision, Instant updatedAt) {
            this(name, description, academicTerm, enrollmentOpen, joinCode, revision, updatedAt, null, false);
        }
    }
    public record SettingsReceipt(String requestId, String fingerprint, SettingsSnapshot result) {}
    private String ownerId;
    private String joinCode;
    private Instant createdAt;
    private Instant updatedAt;
    private List<Student> students = new ArrayList<>();

    public record Student(String userId, String displayName, Instant joinedAt, @JsonIgnore String enrollmentId) {
        public Student(String userId, String displayName, Instant joinedAt) {
            this(userId, displayName, joinedAt, UUID.randomUUID().toString());
        }
    }
}
