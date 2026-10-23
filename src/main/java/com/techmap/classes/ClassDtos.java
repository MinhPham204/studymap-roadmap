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
            @Size(max = 2000) String description) {}

    public record JoinRequest(@NotBlank @Size(max = 100) String code) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ClassResponse(String classId, String name, String description, String ownerId,
                                boolean owner, int studentCount, String joinCode,
                                Instant createdAt, Instant updatedAt, List<Classroom.Student> students) {}

    public record InvitationResponse(String name, String description, boolean joined) {}
}
