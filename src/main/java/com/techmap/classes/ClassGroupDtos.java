package com.techmap.classes;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class ClassGroupDtos {
    private ClassGroupDtos() {}

    public record SaveGroupRequest(@NotBlank @Size(max = 200) String name,
                                   @NotNull @Size(max = 1000) List<@NotBlank String> studentIds) {}

    public record GroupResponse(String groupId, String classId, String name,
                                List<Classroom.Student> members, Instant createdAt, Instant updatedAt) {}
}
