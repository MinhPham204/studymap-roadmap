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
