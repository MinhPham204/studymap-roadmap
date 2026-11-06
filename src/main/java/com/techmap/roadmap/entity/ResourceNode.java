package com.techmap.roadmap.entity;

import lombok.*;
import lombok.experimental.FieldDefaults;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.net.URI;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ResourceNode {
    String resourceId;
    String fileId;
    String title;
    String url;
    String kind;
    String purpose;
    Boolean required;
    Integer order;

    @JsonIgnore
    public boolean isValidResource() {
        boolean legacy = resourceId == null && fileId == null && kind == null && purpose == null
                && required == null && order == null;
        if (legacy) return title != null && !title.isBlank() && url != null && !url.isBlank();
        boolean hasFile = fileId != null && !fileId.isBlank();
        boolean safeExternalUrl = isSafeExternalUrl(url);
        return resourceId != null && !resourceId.isBlank()
                && title != null && !title.isBlank()
                && (hasFile || safeExternalUrl)
                && kind != null && java.util.Set.of("PDF", "DOCX", "IMAGE", "VIDEO", "REFERENCE").contains(kind)
                && purpose != null && java.util.Set.of("LESSON", "PRACTICE", "REFERENCE").contains(purpose)
                && required != null && order != null && order >= 0;
    }

    private boolean isSafeExternalUrl(String value) {
        if (value == null || value.isBlank()) return false;
        try {
            URI uri = URI.create(value);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
