package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.config.aop.context.RoadmapContext;
import com.techmap.roadmap.dto.response.roadmap.RoadmapDraftResponse;
import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.FlashcardSet;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import com.techmap.shared.exception.AppException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RoadmapDraftService {
    private final MongoTemplate mongoTemplate;
    private final RoadmapVersionService versionService;

    public RoadmapDraftResponse getOrInitialize(String roadmapId) {
        RoadmapDraft draft = mongoTemplate.findById(roadmapId, RoadmapDraft.class);
        if (draft == null) {
            RoadMap source = RoadmapContext.getRoadmap();
            if (source == null || !roadmapId.equals(source.getId())) {
                throw new IllegalStateException("Roadmap access context is missing");
            }
            draft = seedFromRoadmap(source);
            try {
                mongoTemplate.insert(draft);
            } catch (DuplicateKeyException concurrentInitialization) {
                draft = mongoTemplate.findById(roadmapId, RoadmapDraft.class);
                if (draft == null) throw concurrentInitialization;
            }
        }
        return toResponse(draft, RoadmapContext.getRoadmap());
    }

    public RoadmapDraft requireDraft(String roadmapId) {
        RoadmapDraft draft = mongoTemplate.findById(roadmapId, RoadmapDraft.class);
        if (draft == null) {
            RoadmapDraftResponse initialized = getOrInitialize(roadmapId);
            draft = mongoTemplate.findById(initialized.getRoadmapId(), RoadmapDraft.class);
        }
        return draft;
    }

    public RoadmapDraftResponse attachActivity(String roadmapId,
            com.techmap.roadmap.dto.request.roadmap.AttachRoadmapActivityRequest request, String actorId) {
        RoadMap roadmap = RoadmapContext.getRoadmap();
        if (roadmap == null || !roadmapId.equals(roadmap.getId())) throw new AppException(com.techmap.shared.exception.ErrorCode.ROADMAP_NOT_EXISTED);
        if (request == null || request.scope() == null || request.assetType() == null
                || request.assetId() == null || request.assetId().isBlank()) {
            throw new AppException(com.techmap.shared.exception.ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        boolean roadmapScope = request.scope() == RoadmapActivityAttachment.Scope.ROADMAP
                && request.nodeId() == null;
        boolean nodeScope = request.scope() == RoadmapActivityAttachment.Scope.NODE
                && request.assetType() == RoadmapActivityAttachment.AssetType.QUIZ
                && request.nodeId() != null;
        if (!roadmapScope && !nodeScope) {
            throw new AppException(com.techmap.shared.exception.ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        RoadmapDraft draft = requireDraft(roadmapId);
        if (nodeScope && (draft.getNodes() == null || draft.getNodes().stream()
                .noneMatch(node -> Objects.equals(node.getNodeId(), request.nodeId())))) {
            throw new AppException(com.techmap.shared.exception.ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        assertOwnedAsset(request.assetType(), request.assetId(), actorId);
        List<RoadmapActivityAttachment> attachments = draft.getAttachments() == null
                ? new ArrayList<>() : new ArrayList<>(draft.getAttachments());
        attachments.add(RoadmapActivityAttachment.builder().logicalActivityId(UUID.randomUUID().toString())
                .scope(request.scope()).nodeId(request.nodeId())
                .assetType(request.assetType()).assetId(request.assetId())
                .position(request.position() == null ? attachments.size() : request.position()).build());
        var result = mongoTemplate.updateFirst(org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("_id").is(roadmapId)
                                .and("checkpointId").is(draft.getCheckpointId())),
                new org.springframework.data.mongodb.core.query.Update().set("attachments", attachments)
                        .set("updatedAt", Instant.now()), RoadmapDraft.class);
        if (result.getModifiedCount() == 0) throw new AppException(com.techmap.shared.exception.ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        draft.setAttachments(attachments);
        return toResponse(draft, roadmap);
    }

    public RoadmapDraftResponse replaceActivity(String roadmapId, String logicalActivityId,
            com.techmap.roadmap.dto.request.roadmap.ReplaceDraftActivityRequest request, String actorId) {
        RoadMap roadmap = RoadmapContext.getRoadmap();
        if (roadmap == null || !roadmapId.equals(roadmap.getId())) throw new AppException(com.techmap.shared.exception.ErrorCode.ROADMAP_NOT_EXISTED);
        RoadmapDraft draft = requireDraft(roadmapId);
        if (!Objects.equals(request.expectedCheckpointId(), draft.getCheckpointId())
                || request.expectedCheckpointSequence() != draft.getCheckpointSequence()) {
            throw new AppException(com.techmap.shared.exception.ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        }
        List<RoadmapActivityAttachment> attachments = draft.getAttachments() == null
                ? new ArrayList<>() : new ArrayList<>(draft.getAttachments());
        int index = -1;
        for (int i = 0; i < attachments.size(); i++) {
            RoadmapActivityAttachment item = attachments.get(i);
            if (Objects.equals(logicalActivityId, item.getLogicalActivityId())) { index = i; break; }
        }
        if (index < 0) throw new AppException(com.techmap.shared.exception.ErrorCode.CANNOT_ACCESS_RESOURCE);
        RoadmapActivityAttachment current = attachments.get(index);
        if (current.getAssetType() != request.assetType() || !Objects.equals(current.getAssetId(), request.expectedAssetId())) {
            throw new AppException(com.techmap.shared.exception.ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        }
        if (request.expectedNodeId() != null && (current.getScope() != RoadmapActivityAttachment.Scope.NODE
                || !Objects.equals(current.getNodeId(), request.expectedNodeId()))) {
            throw new AppException(com.techmap.shared.exception.ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        }
        assertOwnedAsset(current.getAssetType(), current.getAssetId(), actorId);
        assertOwnedAsset(request.assetType(), request.newAssetId(), actorId);
        RoadmapActivityAttachment replacement = RoadmapActivityAttachment.builder()
                .logicalActivityId(current.getLogicalActivityId()).scope(current.getScope()).nodeId(current.getNodeId())
                .assetType(current.getAssetType()).assetId(request.newAssetId()).position(current.getPosition()).build();
        var attachmentMatch = org.springframework.data.mongodb.core.query.Criteria.where("logicalActivityId").is(logicalActivityId)
                .and("assetId").is(request.expectedAssetId()).and("assetType").is(request.assetType());
        if (request.expectedNodeId() != null) attachmentMatch.and("scope").is(RoadmapActivityAttachment.Scope.NODE)
                .and("nodeId").is(request.expectedNodeId());
        Query query = Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(roadmapId)
                .and("checkpointId").is(draft.getCheckpointId())
                .and("checkpointSequence").is(request.expectedCheckpointSequence())
                .and("attachments").elemMatch(attachmentMatch));
        var result = mongoTemplate.updateFirst(query,
                new Update().set("attachments.$", replacement).set("updatedAt", Instant.now()), RoadmapDraft.class);
        if (result.getModifiedCount() == 0) throw new AppException(com.techmap.shared.exception.ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        attachments.set(index, replacement);
        draft.setAttachments(attachments);
        return toResponse(draft, roadmap);
    }

    public RoadmapDraftResponse detachNodeQuiz(String roadmapId, String logicalActivityId,
            com.techmap.roadmap.dto.request.roadmap.DetachDraftQuizRequest request, String actorId) {
        RoadMap roadmap = RoadmapContext.getRoadmap();
        if (roadmap == null || !roadmapId.equals(roadmap.getId())) throw new AppException(com.techmap.shared.exception.ErrorCode.ROADMAP_NOT_EXISTED);
        RoadmapDraft draft = requireDraft(roadmapId);
        if (!Objects.equals(request.expectedCheckpointId(), draft.getCheckpointId())
                || request.expectedCheckpointSequence() != draft.getCheckpointSequence()) {
            throw new AppException(com.techmap.shared.exception.ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        }
        RoadmapActivityAttachment current = (draft.getAttachments() == null ? List.<RoadmapActivityAttachment>of() : draft.getAttachments())
                .stream().filter(item -> Objects.equals(logicalActivityId, item.getLogicalActivityId()))
                .findFirst().orElseThrow(() -> new AppException(com.techmap.shared.exception.ErrorCode.CANNOT_ACCESS_RESOURCE));
        if (current.getScope() != RoadmapActivityAttachment.Scope.NODE
                || current.getAssetType() != RoadmapActivityAttachment.AssetType.QUIZ
                || !Objects.equals(current.getNodeId(), request.expectedNodeId())
                || !Objects.equals(current.getAssetId(), request.expectedAssetId())) {
            throw new AppException(com.techmap.shared.exception.ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        }
        assertOwnedAsset(current.getAssetType(), current.getAssetId(), actorId);

        var attachmentMatch = org.springframework.data.mongodb.core.query.Criteria.where("logicalActivityId").is(logicalActivityId)
                .and("assetId").is(request.expectedAssetId())
                .and("assetType").is(RoadmapActivityAttachment.AssetType.QUIZ)
                .and("scope").is(RoadmapActivityAttachment.Scope.NODE)
                .and("nodeId").is(request.expectedNodeId());
        Query query = Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(roadmapId)
                .and("checkpointId").is(request.expectedCheckpointId())
                .and("checkpointSequence").is(request.expectedCheckpointSequence())
                .and("attachments").elemMatch(attachmentMatch));
        var result = mongoTemplate.updateFirst(query,
                new Update().pull("attachments", attachmentMatch.getCriteriaObject()).set("updatedAt", Instant.now()),
                RoadmapDraft.class);
        if (result.getModifiedCount() == 0) throw new AppException(com.techmap.shared.exception.ErrorCode.DRAFT_PUBLISHED_CONFLICT);

        RoadmapDraft updated = mongoTemplate.findById(roadmapId, RoadmapDraft.class);
        if (updated == null) throw new AppException(com.techmap.shared.exception.ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        return toResponse(updated, roadmap);
    }

    private void assertOwnedAsset(RoadmapActivityAttachment.AssetType type, String assetId, String actorId) {
        boolean owned = switch (type) {
            case QUIZ -> { Quiz value = mongoTemplate.findById(assetId, Quiz.class); yield value != null && Objects.equals(actorId, value.getTeacherId()); }
            case ASSIGNMENT -> { Assignment value = mongoTemplate.findById(assetId, Assignment.class); yield value != null && Objects.equals(actorId, value.getTeacherId()); }
            case FLASHCARD -> { FlashcardSet value = mongoTemplate.findById(assetId, FlashcardSet.class); yield value != null && Objects.equals(actorId, value.getTeacherId()); }
        };
        if (!owned) throw new AppException(com.techmap.shared.exception.ErrorCode.CANNOT_ACCESS_RESOURCE);
    }

    /** Computes the initial Draft without persisting it. */
    public RoadmapDraft seedFromRoadmap(RoadMap roadmap) {
        RoadMap sourceCopy = roadmap;
        RoadmapCategoryResponse category = null;
        String baselineVersionId = null;
        String baselinePublishEventId = null;
        try {
            var latest = versionService.getCurrent(roadmap.getId());
            if (latest != null) {
                baselinePublishEventId = latest.publishEventId();
                category = latest.category();
                sourceCopy = RoadMap.builder().name(latest.name()).description(latest.description())
                        .nodes(latest.nodes() == null ? new ArrayList<>() : new ArrayList<>(latest.nodes()))
                        .edges(latest.edges() == null ? new ArrayList<>() : new ArrayList<>(latest.edges()))
                        .build();
            }
            if (latest == null || baselinePublishEventId == null) {
                try {
                    var legacy = versionService.getLatest(roadmap.getId());
                    baselineVersionId = legacy.getRoadmapVersionId();
                    if (latest == null) {
                        category = legacy.getCategory();
                        sourceCopy = RoadMap.builder().name(legacy.getName()).description(legacy.getDescription())
                                .nodes(legacy.getNodes() == null ? new ArrayList<>() : new ArrayList<>(legacy.getNodes()))
                                .edges(legacy.getEdges() == null ? new ArrayList<>() : new ArrayList<>(legacy.getEdges()))
                                .build();
                    }
                } catch (AppException ignored) { /* imported legacy Published data */ }
            }
        } catch (AppException noPublishedVersion) {
            // Roadmaps created before versioning still seed their first Draft from the legacy source.
            if (roadmap.getCategory() != null) {
                category = RoadmapCategoryResponse.builder().id(roadmap.getCategory().getId())
                        .name(roadmap.getCategory().getName()).description(roadmap.getCategory().getDescription()).build();
            }
        }
        return RoadmapDraft.builder()
                .id(roadmap.getId())
                .roadmapId(roadmap.getId())
                .name(sourceCopy.getName())
                .description(sourceCopy.getDescription())
                .nodes(sourceCopy.getNodes() == null ? new ArrayList<>() : new ArrayList<>(sourceCopy.getNodes()))
                .edges(sourceCopy.getEdges() == null ? new ArrayList<>() : new ArrayList<>(sourceCopy.getEdges()))
                .category(category)
                .baseRoadmapVersionId(baselineVersionId)
                .basePublishEventId(baselinePublishEventId)
                .checkpointSequence(0)
                .updatedAt(Instant.now())
                .build();
    }

    private RoadmapDraftResponse toResponse(RoadmapDraft draft, RoadMap source) {
        return RoadmapDraftResponse.builder()
                .id(draft.getRoadmapId())
                .roadmapId(draft.getRoadmapId())
                .name(draft.getName())
                .description(draft.getDescription())
                .nodes(draft.getNodes())
                .edges(draft.getEdges())
                .attachments(draft.getAttachments() == null ? List.of() : draft.getAttachments())
                .category(draft.getCategory())
                .ownerId(source == null ? null : source.getOwnerId())
                .imageUrl(source == null ? null : source.getImageUrl())
                .scope(source == null ? null : source.getScope())
                .creationSource(source == null ? null : source.getCreationSource())
                .baseRoadmapVersionId(draft.getBaseRoadmapVersionId())
                .basePublishEventId(draft.getBasePublishEventId())
                .latestRoadmapVersionId(latestVersionId(draft.getRoadmapId()))
                .checkpointId(draft.getCheckpointId())
                .checkpointSequence(draft.getCheckpointSequence())
                .updatedAt(draft.getUpdatedAt())
                .build();
    }

    private String latestVersionId(String roadmapId) {
        try {
            var latest = versionService.getLatest(roadmapId);
            return latest == null ? null : latest.getRoadmapVersionId();
        }
        catch (AppException noPublishedVersion) { return null; }
    }
}
