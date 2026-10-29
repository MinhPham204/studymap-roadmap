package com.techmap.classes;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class ClassAnnouncementDtos {
    private ClassAnnouncementDtos() {}
    public record CreateAnnouncementRequest(
            @NotBlank @Pattern(regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String requestId,
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 5000) String body,
            @Size(max = 100) String groupId) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AnnouncementResponse(String announcementId, String classId, String groupId,
                                       String title, String body, Instant createdAt, Integer pendingNotifications,
                                       String allocationId) {}
}
