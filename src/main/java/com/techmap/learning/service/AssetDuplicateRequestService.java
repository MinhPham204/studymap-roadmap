package com.techmap.learning.service;

import com.techmap.learning.entity.LearningAssetDuplicateRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AssetDuplicateRequestService {
    private final MongoTemplate mongo;

    public Reservation reserve(String type, String sourceId, String actorId, String title, String requestId) {
        return reserve(type, sourceId, actorId, title, requestId, null);
    }

    public Reservation reserve(String type, String sourceId, String actorId, String title, String requestId,
                               String payloadHash) {
        if (blank(requestId)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "requestId is required");
        String id = UUID.nameUUIDFromBytes((type + ":" + sourceId + ":" + actorId + ":" + requestId)
                .getBytes(StandardCharsets.UTF_8)).toString();
        LearningAssetDuplicateRequest request = LearningAssetDuplicateRequest.builder().id(id).assetType(type)
                .sourceAssetId(sourceId).actorId(actorId).title(title).payloadHash(payloadHash)
                .status("PENDING").createdAt(Instant.now()).build();
        try {
            mongo.insert(request);
            return new Reservation(id, null);
        } catch (DuplicateKeyException duplicate) {
            LearningAssetDuplicateRequest existing = mongo.findById(id, LearningAssetDuplicateRequest.class);
            if (existing != null && existing.matches(type, sourceId, actorId, title, payloadHash)
                    && "COMPLETED".equals(existing.getStatus()) && !blank(existing.getAssetId())) {
                return new Reservation(id, existing.getAssetId());
            }
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Duplicate request is pending or its payload changed");
        }
    }

    public void complete(Reservation reservation, String assetId) {
        LearningAssetDuplicateRequest request = mongo.findById(reservation.id(), LearningAssetDuplicateRequest.class);
        if (request == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Duplicate request reservation was lost");
        request.setAssetId(assetId);
        request.setStatus("COMPLETED");
        request.setCompletedAt(Instant.now());
        mongo.save(request);
    }

    public void abandon(Reservation reservation) {
        mongo.remove(Query.query(Criteria.where("_id").is(reservation.id())), LearningAssetDuplicateRequest.class);
    }

    public record Reservation(String id, String existingAssetId) {
        public boolean isReplay() { return existingAssetId != null; }
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }
}
