package com.techmap.learning.entity;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Objects;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Document(collection = "LearningAssetDuplicateRequest")
public class LearningAssetDuplicateRequest {
    @Id String id;
    String assetType;
    String sourceAssetId;
    String actorId;
    String title;
    String payloadHash;
    String status;
    String assetId;
    Instant createdAt;
    Instant completedAt;

    public boolean matches(String type, String sourceId, String actor, String requestedTitle) {
        return Objects.equals(assetType, type) && Objects.equals(sourceAssetId, sourceId)
                && Objects.equals(actorId, actor) && Objects.equals(title, requestedTitle);
    }

    public boolean matches(String type, String sourceId, String actor, String requestedTitle, String requestedPayloadHash) {
        return matches(type, sourceId, actor, requestedTitle)
                && Objects.equals(payloadHash, requestedPayloadHash);
    }
}
