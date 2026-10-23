package com.techmap.classes;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
@Document("ClassGroup")
public class ClassGroup {
    @Id
    private String id;
    @Indexed
    private String classId;
    private String name;
    // Bind group membership to the current enrollment, not only to a user ID.
    private List<Classroom.Student> members = new ArrayList<>();
    private Instant createdAt;
    private Instant updatedAt;
}
