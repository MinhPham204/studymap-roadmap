package com.techmap.classes;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Instant;

public final class ClassAnnouncementDtos {
    private ClassAnnouncementDtos() {}
    public record CreateAnnouncementRequest(
            @NotBlank @Pattern(regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") String requestId,
            @NotBlank @Size(max = 200) String title,
            @NotBlank @Size(max = 5000) String body,
            @Size(max = 100) String groupId, String bodyFormat) {
        public CreateAnnouncementRequest(String requestId, String title, String body, String groupId) {
            this(requestId, title, body, groupId, null);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AnnouncementResponse(String announcementId, String classId, String groupId,
                                       String title, String body, Instant createdAt, Integer pendingNotifications,
                                       long revision, boolean pinned, Instant updatedAt,
                                       String bodyFormat, String bodySource, ClassDtos.TeacherProfile author, Audience audience) {}
    public record Audience(String type, String groupId, String displayName) {}
    public record AnnouncementPage(java.util.List<AnnouncementResponse> items, String nextCursor) {}

    public record EditAnnouncementRequest(@NotBlank String requestId,
            @NotNull @PositiveOrZero Long expectedRevision,
            @NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 5000) String body,
            String bodyFormat, boolean notifyStudents) {
        public EditAnnouncementRequest(String requestId, Long expectedRevision, String title, String body) {
            this(requestId, expectedRevision, title, body, null, false);
        }
    }
    public record PinAnnouncementRequest(@NotBlank String requestId,
            @NotNull @PositiveOrZero Long expectedRevision, @NotNull Boolean pinned) {}
}
