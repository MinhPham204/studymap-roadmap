package com.techmap.roadmap.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.learning.entity.Quiz;
import com.techmap.roadmap.dto.response.roadmap.RoadmapVersionResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.RoadmapDraftCheckpoint;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishedVersion;
import com.techmap.roadmap.entity.LegacyClassPublishedSnapshot;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.RoadmapPublishEvent;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class RoadmapVersionService {
    private static final String CHECKPOINT_REQUEST_CHANNEL = "roadmap-draft-checkpoint-requests";

    private final MongoTemplate mongoTemplate;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.roadmap.publish-checkpoint-timeout-ms:15000}")
    private long checkpointTimeoutMs;

    @Value("${app.roadmap.checkpoint-staging-retention-hours:24}")
    private long stagingRetentionHours;

    /** Publishes the durable Draft as the single current learner-facing snapshot. */
    public RoadmapPublishedResponse publishCurrent(String roadmapId, String publishRequestId, String actorId) {
        return publishCurrent(roadmapId, publishRequestId, actorId, Map.of());
    }

    public RoadmapPublishedResponse publishCurrent(String roadmapId, String publishRequestId, String actorId,
            Map<String, com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.ConflictResolution> resolutions) {
        return publishCurrent(roadmapId, publishRequestId, actorId, resolutions, Map.of());
    }

    public RoadmapPublishedResponse publishCurrent(String roadmapId, String publishRequestId, String actorId,
            Map<String, com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.ConflictResolution> resolutions,
            Map<String, com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.PlacementResolution> placementChoices) {
        String requestKey = requestKey(roadmapId, publishRequestId);
        RoadmapPublishEvent priorEvent = mongoTemplate.findById(requestKey, RoadmapPublishEvent.class);
        if (priorEvent != null) return getCurrent(roadmapId);

        RoadmapPublishedCurrent lastCurrent = mongoTemplate.findById(roadmapId, RoadmapPublishedCurrent.class);
        if (lastCurrent != null && lastCurrent.getOutboxEntries() != null
                && lastCurrent.getOutboxEntries().stream().anyMatch(entry -> requestKey.equals(entry.getId()))) {
            ensureOutboxEvents(lastCurrent);
            return toCurrentResponse(lastCurrent);
        }
        if (lastCurrent != null && requestKey.equals(lastCurrent.getLastPublishRequestKey())) {
            ensureOutboxEvents(lastCurrent);
            return toCurrentResponse(lastCurrent);
        }

        RoadmapDraftCheckpoint staged = mongoTemplate.findById(requestKey, RoadmapDraftCheckpoint.class);
        if (staged == null) {
            awaitRequestedCheckpoint(roadmapId, publishRequestId, requestKey);
            staged = mongoTemplate.findById(requestKey, RoadmapDraftCheckpoint.class);
        }
        if (staged == null) throw new AppException(ErrorCode.DRAFT_CHECKPOINT_NOT_CONFIRMED);

        validateCheckpointGraph(staged);

        if (lastCurrent != null) {
            RoadmapDraft draft = mongoTemplate.findById(roadmapId, RoadmapDraft.class);
            if (draft != null && lastCurrent.getCheckpointId() != null && isLatestPublishOfCheckpoint(lastCurrent)
                    && java.util.Objects.equals(draft.getCheckpointId(), lastCurrent.getCheckpointId())
                    && !java.util.Objects.equals(draft.getBasePublishEventId(), lastCurrent.getPublishEventId())) {
                // Recover the baseline write if a prior publish committed the Published document
                // but the follow-up Draft metadata update was interrupted.
                mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(roadmapId)
                                .and("checkpointId").is(lastCurrent.getCheckpointId())),
                        new Update().set("basePublishEventId", lastCurrent.getPublishEventId()), RoadmapDraft.class);
                draft.setBasePublishEventId(lastCurrent.getPublishEventId());
            }
            applyAttachmentConflictResolutions(staged, lastCurrent, draft, resolutions);
            inheritVideoGateConfigurations(staged, lastCurrent);
        }
        RoadmapPublishedCurrent previous = lastCurrent;
        String eventId = new ObjectId().toHexString();
        List<RoadmapPublishedCurrent.PlacementResolution> placementResolutions = reconcilePlacements(
                roadmapId, staged, lastCurrent, placementChoices == null ? Map.of() : placementChoices, eventId);
        Instant publishedAt = Instant.now();
        List<RoadmapPublishEvent.Change> changes = new java.util.ArrayList<>(diff(
                previous == null ? List.of() : previous.getNodes(),
                previous == null ? List.of() : previous.getEdges(),
                staged.getNodes(), staged.getEdges(), staged.getAttachments()));
        if (previous != null && (!java.util.Objects.equals(previous.getName(), staged.getName())
                || !java.util.Objects.equals(previous.getDescription(), staged.getDescription()))) {
            changes.add(RoadmapPublishEvent.Change.builder().type("ROADMAP_UPDATED")
                    .titleBefore(previous.getName()).titleAfter(staged.getName()).build());
        }
        changes = new java.util.ArrayList<>(diffAttachments(changes, previous == null ? List.of() : previous.getAttachments(),
                staged.getAttachments()));
        appendNewResources(changes, previous == null ? previouslyPublishedNodes(roadmapId) : previous.getNodes(), staged.getNodes());
        for (var resolution : placementResolutions) {
            if (!java.util.Objects.equals(eventId, resolution.getPublishEventId())) continue;
            changes.add(RoadmapPublishEvent.Change.builder()
                    .type("HIDE".equals(resolution.getAction()) ? "CLASS_ACTIVITY_HIDDEN" : "CLASS_ACTIVITY_MOVED")
                    .logicalId(resolution.getPlacementId()).allocationId(resolution.getAllocationId()).build());
        }
        List<RoadmapPublishedCurrent.OutboxEntry> outboxEntries = new java.util.ArrayList<>(
                previous == null || previous.getOutboxEntries() == null ? List.of() : previous.getOutboxEntries());
        outboxEntries.add(RoadmapPublishedCurrent.OutboxEntry.builder().id(requestKey).roadmapId(roadmapId)
                .publishRequestId(publishRequestId).actorId(actorId).checkpointId(staged.getCheckpointId())
                .publishedEventId(eventId).basePublishEventId(staged.getBasePublishEventId())
                .affectedAllocationIds(affectedAllocations(roadmapId, changes))
                .checkpointSequence(staged.getCheckpointSequence()).createdAt(publishedAt)
                .deliveryStatus("PENDING").changes(changes).build());
        RoadmapPublishedCurrent current = RoadmapPublishedCurrent.builder()
                .roadmapId(roadmapId)
                .publishEventId(eventId)
                .publishRequestId(publishRequestId)
                .checkpointId(staged.getCheckpointId())
                .checkpointSequence(staged.getCheckpointSequence())
                .name(staged.getName()).description(staged.getDescription())
                .nodes(staged.getNodes()).edges(staged.getEdges()).category(staged.getCategory())
                .attachments(staged.getAttachments() == null ? List.of() : staged.getAttachments())
                .placementResolutions(placementResolutions)
                .publishedBy(actorId).publishedAt(publishedAt)
                .lastPublishRequestKey(requestKey).lastPublishDeliveryStatus("PENDING")
                .lastPublishChanges(changes)
                .outboxEntries(outboxEntries)
                .build();
        current = savePublishedCurrent(previous, current);
        makePublishedQuizAttachmentsVisible(current);

        ensureOutboxEvents(current);
        mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(roadmapId)),
                new Update().set("basePublishEventId", eventId), RoadmapDraft.class);
        mongoTemplate.remove(Query.query(Criteria.where("_id").is(requestKey)), RoadmapDraftCheckpoint.class);
        return toCurrentResponse(current);
    }

    /** Quiz assets attached to a published Draft must be visible to learners. */
    private void makePublishedQuizAttachmentsVisible(RoadmapPublishedCurrent current) {
        List<String> quizIds = (current.getAttachments() == null ? List.<RoadmapActivityAttachment>of()
                : current.getAttachments()).stream()
                .filter(attachment -> attachment.getAssetType() == RoadmapActivityAttachment.AssetType.QUIZ)
                .map(RoadmapActivityAttachment::getAssetId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();

        if (!quizIds.isEmpty()) {
            mongoTemplate.updateMulti(Query.query(Criteria.where("_id").in(quizIds)),
                    new Update().set("visible", true), Quiz.class);
        }
    }

    /** Replace exactly one asset reference without publishing unrelated Draft changes. */
    public RoadmapPublishedResponse replaceCurrentActivity(String roadmapId,
            com.techmap.roadmap.dto.request.roadmap.ReplacePublishedActivityRequest request, String actorId) {
        String requestKey = roadmapId + ":activity-patch:" + request.requestId();
        RoadmapPublishedCurrent previous = mongoTemplate.findById(roadmapId, RoadmapPublishedCurrent.class);
        if (previous == null) throw new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND);
        if (previous.getOutboxEntries() != null && previous.getOutboxEntries().stream()
                .anyMatch(entry -> requestKey.equals(entry.getId()))) {
            ensureOutboxEvents(previous);
            return toCurrentResponse(previous);
        }
        if (!java.util.Objects.equals(previous.getPublishEventId(), request.expectedPublishEventId())) {
            throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        }
        List<com.techmap.roadmap.entity.RoadmapActivityAttachment> attachments = new java.util.ArrayList<>(
                previous.getAttachments() == null ? List.of() : previous.getAttachments());
        int index = -1;
        for (int i = 0; i < attachments.size(); i++) {
            var attachment = attachments.get(i);
            if (request.expectedAssetId().equals(attachment.getAssetId())
                    && request.assetType() == attachment.getAssetType()) {
                // The logical ID is supplied in the route by the controller as an extra field below.
                if (java.util.Objects.equals(attachment.getLogicalActivityId(), request.logicalActivityId())) index = i;
            }
        }
        if (index < 0) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        assertOwnedAsset(request.assetType(), request.newAssetId(), actorId);
        var oldAttachment = attachments.get(index);
        var replacement = com.techmap.roadmap.entity.RoadmapActivityAttachment.builder()
                .logicalActivityId(oldAttachment.getLogicalActivityId()).scope(oldAttachment.getScope())
                .nodeId(oldAttachment.getNodeId()).assetType(oldAttachment.getAssetType())
                .assetId(request.newAssetId()).position(oldAttachment.getPosition()).build();
        attachments.set(index, replacement);
        String eventId = new ObjectId().toHexString();
        Instant now = Instant.now();
        var change = RoadmapPublishEvent.Change.builder().type("ACTIVITY_UPDATED")
                .logicalId(oldAttachment.getLogicalActivityId()).assetIdBefore(oldAttachment.getAssetId())
                .assetIdAfter(request.newAssetId()).titleBefore(assetTitle(request.assetType(), oldAttachment.getAssetId()))
                .titleAfter(assetTitle(request.assetType(), request.newAssetId())).build();
        List<RoadmapPublishEvent.Change> changes = List.of(change);
        List<RoadmapPublishedCurrent.OutboxEntry> entries = new java.util.ArrayList<>(
                previous.getOutboxEntries() == null ? List.of() : previous.getOutboxEntries());
        entries.add(RoadmapPublishedCurrent.OutboxEntry.builder().id(requestKey).roadmapId(roadmapId)
                .publishRequestId("activity-patch:" + request.requestId()).actorId(actorId).eventType("ACTIVITY_PATCH")
                .previousPublishEventId(previous.getPublishEventId()).publishedEventId(eventId)
                .basePublishEventId(previous.getPublishEventId()).checkpointId(previous.getCheckpointId())
                .affectedAllocationIds(mongoTemplate.find(Query.query(Criteria.where("roadmapId").is(roadmapId)),
                        com.techmap.classes.ClassRoadmapAllocation.class).stream()
                        .map(com.techmap.classes.ClassRoadmapAllocation::getId).toList())
                .checkpointSequence(previous.getCheckpointSequence()).createdAt(now).deliveryStatus("PENDING")
                .changes(changes).build());
        RoadmapPublishedCurrent next = RoadmapPublishedCurrent.builder().roadmapId(roadmapId)
                .publishEventId(eventId).publishRequestId(request.requestId()).checkpointId(previous.getCheckpointId())
                .checkpointSequence(previous.getCheckpointSequence()).name(previous.getName())
                .description(previous.getDescription()).nodes(previous.getNodes()).edges(previous.getEdges())
                .category(previous.getCategory()).attachments(attachments)
                .placementResolutions(previous.getPlacementResolutions()).publishedBy(actorId).publishedAt(now)
                .lastPublishRequestKey(requestKey).lastPublishDeliveryStatus("PENDING")
                .lastPublishChanges(changes).outboxEntries(entries).build();
        RoadmapPublishedCurrent saved = savePublishedCurrent(previous, next);
        ensureOutboxEvents(saved);
        return toCurrentResponse(saved);
    }

    private void assertOwnedAsset(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType type,
            String assetId, String actorId) {
        boolean owned = switch (type) {
            case QUIZ -> { var asset = mongoTemplate.findById(assetId, com.techmap.learning.entity.Quiz.class); yield asset != null && actorId.equals(asset.getTeacherId()); }
            case ASSIGNMENT -> { var asset = mongoTemplate.findById(assetId, com.techmap.learning.entity.Assignment.class); yield asset != null && actorId.equals(asset.getTeacherId()); }
            case FLASHCARD -> { var asset = mongoTemplate.findById(assetId, com.techmap.learning.entity.FlashcardSet.class); yield asset != null && actorId.equals(asset.getTeacherId()); }
        };
        if (!owned) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
    }

    private String assetTitle(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType type, String assetId) {
        return switch (type) {
            case QUIZ -> { var asset = mongoTemplate.findById(assetId, com.techmap.learning.entity.Quiz.class); yield asset == null ? null : asset.getTitle(); }
            case ASSIGNMENT -> { var asset = mongoTemplate.findById(assetId, com.techmap.learning.entity.Assignment.class); yield asset == null ? null : asset.getTitle(); }
            case FLASHCARD -> { var asset = mongoTemplate.findById(assetId, com.techmap.learning.entity.FlashcardSet.class); yield asset == null ? null : asset.getTitle(); }
        };
    }

    private RoadmapPublishedCurrent savePublishedCurrent(RoadmapPublishedCurrent previous,
            RoadmapPublishedCurrent replacement) {
        if (previous == null) {
            try {
                mongoTemplate.insert(replacement);
                return replacement;
            } catch (DuplicateKeyException concurrentPublish) {
                throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
            }
        }
        Query compareAndSet = Query.query(Criteria.where("_id").is(previous.getRoadmapId())
                .and("publishEventId").is(previous.getPublishEventId()));
        Update update = new Update()
                .set("publishEventId", replacement.getPublishEventId())
                .set("publishRequestId", replacement.getPublishRequestId())
                .set("checkpointId", replacement.getCheckpointId())
                .set("checkpointSequence", replacement.getCheckpointSequence())
                .set("name", replacement.getName()).set("description", replacement.getDescription())
                .set("nodes", replacement.getNodes()).set("edges", replacement.getEdges())
                .set("attachments", replacement.getAttachments())
                .set("placementResolutions", replacement.getPlacementResolutions())
                .set("category", replacement.getCategory()).set("publishedBy", replacement.getPublishedBy())
                .set("publishedAt", replacement.getPublishedAt())
                .set("lastPublishRequestKey", replacement.getLastPublishRequestKey())
                .set("lastPublishDeliveryStatus", replacement.getLastPublishDeliveryStatus())
                .set("lastPublishChanges", replacement.getLastPublishChanges())
                .set("outboxEntries", replacement.getOutboxEntries());
        RoadmapPublishedCurrent saved = mongoTemplate.findAndModify(compareAndSet, update,
                FindAndModifyOptions.options().returnNew(true), RoadmapPublishedCurrent.class);
        if (saved == null) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        return saved;
    }

    private void validateCheckpointGraph(RoadmapDraftCheckpoint checkpoint) {
        List<com.techmap.roadmap.entity.Node> nodes = checkpoint.getNodes() == null ? List.of() : checkpoint.getNodes();
        List<com.techmap.roadmap.entity.Edge> edges = checkpoint.getEdges() == null ? List.of() : checkpoint.getEdges();
        java.util.Set<String> nodeIds = new java.util.HashSet<>();
        for (var node : nodes) {
            if (node == null || node.getNodeId() == null || node.getNodeId().isBlank()
                    || !nodeIds.add(node.getNodeId())) {
                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
            }
        }
        for (var edge : edges) {
            if (edge == null || edge.getEdgeId() == null || edge.getEdgeId().isBlank()
                    || !nodeIds.contains(edge.getSource()) || !nodeIds.contains(edge.getTarget())) {
                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
            }
        }
        java.util.Set<String> logicalIds = new java.util.HashSet<>();
        for (var attachment : checkpoint.getAttachments() == null ? List.<com.techmap.roadmap.entity.RoadmapActivityAttachment>of() : checkpoint.getAttachments()) {
            if (attachment == null || attachment.getLogicalActivityId() == null || attachment.getLogicalActivityId().isBlank()
                    || !logicalIds.add(attachment.getLogicalActivityId()) || attachment.getAssetId() == null
                    || attachment.getAssetId().isBlank() || attachment.getScope() == null || attachment.getAssetType() == null
                    || (attachment.getScope() == com.techmap.roadmap.entity.RoadmapActivityAttachment.Scope.NODE
                        && !nodeIds.contains(attachment.getNodeId()))
                    || (attachment.getScope() == com.techmap.roadmap.entity.RoadmapActivityAttachment.Scope.ROADMAP
                        && attachment.getNodeId() != null)) {
                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
            }
        }
    }

    private List<RoadmapPublishedCurrent.PlacementResolution> reconcilePlacements(String roadmapId,
            RoadmapDraftCheckpoint checkpoint, RoadmapPublishedCurrent previous,
            Map<String, com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.PlacementResolution> choices,
            String publishEventId) {
        List<com.techmap.classes.ClassActivityPlacement> placements = mongoTemplate.find(
                Query.query(Criteria.where("roadmapId").is(roadmapId).and("active").is(true)),
                com.techmap.classes.ClassActivityPlacement.class);
        java.util.Set<String> nodeIds = (checkpoint.getNodes() == null ? List.<com.techmap.roadmap.entity.Node>of() : checkpoint.getNodes())
                .stream().map(com.techmap.roadmap.entity.Node::getNodeId).collect(java.util.stream.Collectors.toSet());
        Map<String, RoadmapPublishedCurrent.PlacementResolution> previousDecisions = previous == null
                || previous.getPlacementResolutions() == null ? Map.of() : previous.getPlacementResolutions().stream()
                .collect(java.util.stream.Collectors.toMap(RoadmapPublishedCurrent.PlacementResolution::getPlacementId,
                        r -> r, (left, right) -> right));
        Map<String, com.techmap.classes.ClassActivityPlacement> stale = placements.stream()
                .filter(p -> {
                    var decision = previousDecisions.get(p.getId());
                    if (decision != null && "HIDE".equals(decision.getAction())) return false;
                    String nodeId = decision != null && "MOVE_TO_NODE".equals(decision.getAction())
                            ? decision.getTargetNodeId() : p.getNodeId();
                    return (decision == null ? p.getScope() : "MOVE_TO_NODE".equals(decision.getAction())
                            ? RoadmapActivityAttachment.Scope.NODE : p.getScope()) == RoadmapActivityAttachment.Scope.NODE
                            && !nodeIds.contains(nodeId);
                })
                .collect(java.util.stream.Collectors.toMap(com.techmap.classes.ClassActivityPlacement::getId, p -> p));
        if (!choices.keySet().equals(stale.keySet())) {
            if (!stale.isEmpty()) throw new AppException(ErrorCode.PLACEMENT_RECONCILIATION_REQUIRED);
            if (!choices.isEmpty()) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        List<RoadmapPublishedCurrent.PlacementResolution> resolved = new java.util.ArrayList<>();
        java.util.Set<String> activeIds = placements.stream().map(com.techmap.classes.ClassActivityPlacement::getId)
                .collect(java.util.stream.Collectors.toSet());
        if (previous != null && previous.getPlacementResolutions() != null) {
            previous.getPlacementResolutions().stream().filter(r -> activeIds.contains(r.getPlacementId()))
                    .forEach(resolved::add);
        }
        for (Map.Entry<String, com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.PlacementResolution> item : choices.entrySet()) {
            com.techmap.classes.ClassActivityPlacement placement = stale.get(item.getKey());
            var choice = item.getValue();
            if (placement == null || choice == null || !java.util.Objects.equals(placement.getAllocationId(), choice.allocationId())) {
                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
            }
            var allocation = mongoTemplate.findById(placement.getAllocationId(), com.techmap.classes.ClassRoadmapAllocation.class);
            if (allocation == null || !java.util.Objects.equals(roadmapId, allocation.getRoadmapId())) {
                throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
            }
            String targetNodeId = choice.targetNodeId();
            switch (choice.action()) {
                case MOVE_TO_NODE -> {
                    if (targetNodeId == null || !nodeIds.contains(targetNodeId)) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
                }
                case HIDE -> {
                    if (targetNodeId != null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
                }
            }
            resolved.removeIf(r -> java.util.Objects.equals(placement.getId(), r.getPlacementId()));
            resolved.add(RoadmapPublishedCurrent.PlacementResolution.builder().placementId(placement.getId())
                    .allocationId(placement.getAllocationId()).action(choice.action().name()).targetNodeId(targetNodeId)
                    .publishEventId(publishEventId).build());
        }
        return List.copyOf(resolved);
    }

    public List<com.techmap.roadmap.dto.response.roadmap.PlacementImpactResponse> previewPlacementImpacts(String roadmapId) {
        RoadmapDraft draft = mongoTemplate.findById(roadmapId, RoadmapDraft.class);
        if (draft == null) return List.of();
        java.util.Set<String> nodeIds = (draft.getNodes() == null ? List.<com.techmap.roadmap.entity.Node>of() : draft.getNodes())
                .stream().map(com.techmap.roadmap.entity.Node::getNodeId).collect(java.util.stream.Collectors.toSet());
        List<com.techmap.roadmap.dto.response.roadmap.PlacementImpactResponse.NodeChoice> choices = draft.getNodes() == null
                ? List.of() : draft.getNodes().stream().map(n -> new com.techmap.roadmap.dto.response.roadmap.PlacementImpactResponse.NodeChoice(n.getNodeId(), n.getLabel())).toList();
        RoadmapPublishedCurrent current = mongoTemplate.findById(roadmapId, RoadmapPublishedCurrent.class);
        Map<String, RoadmapPublishedCurrent.PlacementResolution> prior = current == null || current.getPlacementResolutions() == null
                ? Map.of() : current.getPlacementResolutions().stream().collect(java.util.stream.Collectors.toMap(
                RoadmapPublishedCurrent.PlacementResolution::getPlacementId, r -> r, (left, right) -> right));
        return mongoTemplate.find(Query.query(Criteria.where("roadmapId").is(roadmapId).and("active").is(true)),
                        com.techmap.classes.ClassActivityPlacement.class).stream()
                .filter(p -> {
                    var decision = prior.get(p.getId());
                    if (decision != null && "HIDE".equals(decision.getAction())) return false;
                    String nodeId = decision != null && "MOVE_TO_NODE".equals(decision.getAction()) ? decision.getTargetNodeId() : p.getNodeId();
                    return (decision == null ? p.getScope() : "MOVE_TO_NODE".equals(decision.getAction())
                            ? RoadmapActivityAttachment.Scope.NODE : p.getScope()) == RoadmapActivityAttachment.Scope.NODE
                            && !nodeIds.contains(nodeId);
                })
                .map(p -> {
                    var allocation = mongoTemplate.findById(p.getAllocationId(), com.techmap.classes.ClassRoadmapAllocation.class);
                    return new com.techmap.roadmap.dto.response.roadmap.PlacementImpactResponse(p.getId(), p.getAllocationId(),
                            allocation == null ? null : allocation.getClassId(), p.getAssetType().name(), p.getAssetId(),
                            p.getLogicalActivityId(), p.getNodeId(), choices);
                }).toList();
    }

    private List<String> affectedAllocations(String roadmapId, List<RoadmapPublishEvent.Change> changes) {
        List<String> all = mongoTemplate.find(Query.query(Criteria.where("roadmapId").is(roadmapId)),
                com.techmap.classes.ClassRoadmapAllocation.class).stream()
                .map(com.techmap.classes.ClassRoadmapAllocation::getId).toList();
        boolean sharedChange = changes.stream().anyMatch(change -> change.getAllocationId() == null);
        return sharedChange ? all : changes.stream().map(RoadmapPublishEvent.Change::getAllocationId)
                .filter(java.util.Objects::nonNull).distinct().toList();
    }

    private void ensureOutboxEvents(RoadmapPublishedCurrent current) {
        if (current.getOutboxEntries() == null) return;
        current.getOutboxEntries().forEach(entry -> {
            if (entry.getId() == null || mongoTemplate.findById(entry.getId(), RoadmapPublishEvent.class) != null) return;
            RoadmapPublishEvent event = RoadmapPublishEvent.builder().id(entry.getId())
                    .roadmapId(entry.getRoadmapId()).publishRequestId(entry.getPublishRequestId())
                    .actorId(entry.getActorId()).checkpointId(entry.getCheckpointId())
                    .eventType(entry.getEventType()).previousPublishEventId(entry.getPreviousPublishEventId())
                    .publishedEventId(entry.getPublishedEventId()).basePublishEventId(entry.getBasePublishEventId())
                    .affectedAllocationIds(entry.getAffectedAllocationIds())
                    .checkpointSequence(entry.getCheckpointSequence()).createdAt(entry.getCreatedAt())
                    .deliveryStatus(entry.getDeliveryStatus()).changes(entry.getChanges()).build();
            try {
                mongoTemplate.insert(event);
            } catch (DuplicateKeyException concurrentRetry) {
                // A concurrent retry already inserted the idempotent outbox record.
            }
        });
    }

    public List<com.techmap.roadmap.dto.response.roadmap.RoadmapAttachmentConflictResponse> getAttachmentConflicts(String roadmapId) {
        RoadmapDraft draft = mongoTemplate.findById(roadmapId, RoadmapDraft.class);
        RoadmapPublishedCurrent current = mongoTemplate.findById(roadmapId, RoadmapPublishedCurrent.class);
        if (draft == null || current == null) return List.of();
        List<String> patched = patchedAttachmentIdsSince(draft.getBasePublishEventId(), current);
        Map<String, RoadmapActivityAttachment> draftById = attachmentMap(draft.getAttachments());
        Map<String, RoadmapActivityAttachment> currentById = attachmentMap(current.getAttachments());
        return patched.stream().filter(id -> draftById.containsKey(id) && currentById.containsKey(id)
                && !java.util.Objects.equals(draftById.get(id).getAssetId(), currentById.get(id).getAssetId()))
                .map(id -> {
                    var d = draftById.get(id); var p = currentById.get(id);
                    return new com.techmap.roadmap.dto.response.roadmap.RoadmapAttachmentConflictResponse(
                            id, d.getAssetType().name(), d.getAssetId(), p.getAssetId(), d.getNodeId(), d.getScope().name());
                }).toList();
    }

    private boolean isLatestPublishOfCheckpoint(RoadmapPublishedCurrent current) {
        return current.getOutboxEntries() != null && current.getOutboxEntries().stream().anyMatch(entry ->
                java.util.Objects.equals(entry.getPublishedEventId(), current.getPublishEventId())
                        && !"ACTIVITY_PATCH".equals(entry.getEventType())
                        && java.util.Objects.equals(entry.getCheckpointId(), current.getCheckpointId()));
    }

    private void applyAttachmentConflictResolutions(RoadmapDraftCheckpoint staged, RoadmapPublishedCurrent current,
            RoadmapDraft draft,
            Map<String, com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.ConflictResolution> resolutions) {
        String base = staged.getBasePublishEventId() != null ? staged.getBasePublishEventId()
                : draft == null ? null : draft.getBasePublishEventId();
        if (java.util.Objects.equals(base, current.getPublishEventId())) {
            if (resolutions != null && !resolutions.isEmpty()) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
            return;
        }
        List<String> ids = patchedAttachmentIdsSince(base, current);
        Map<String, RoadmapActivityAttachment> draftById = attachmentMap(staged.getAttachments());
        Map<String, RoadmapActivityAttachment> currentById = attachmentMap(current.getAttachments());
        java.util.Set<String> conflicts = ids.stream().filter(id -> draftById.containsKey(id) && currentById.containsKey(id)
                && !java.util.Objects.equals(draftById.get(id).getAssetId(), currentById.get(id).getAssetId()))
                .collect(java.util.stream.Collectors.toSet());
        Map<String, com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.ConflictResolution> choices = resolutions == null ? Map.of() : resolutions;
        if (!choices.keySet().equals(conflicts)) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        for (String id : conflicts) {
            if (choices.get(id) == com.techmap.roadmap.dto.request.roadmap.PublishRoadmapRequest.ConflictResolution.KEEP_PUBLISHED) {
                var old = draftById.get(id); var latest = currentById.get(id);
                int index = staged.getAttachments().indexOf(old);
                staged.getAttachments().set(index, RoadmapActivityAttachment.builder().logicalActivityId(id)
                        .scope(old.getScope()).nodeId(old.getNodeId()).assetType(old.getAssetType())
                        .assetId(latest.getAssetId()).position(old.getPosition()).build());
            }
        }
    }

    private void inheritVideoGateConfigurations(com.techmap.roadmap.entity.RoadmapDraftCheckpoint staged,
                                                RoadmapPublishedCurrent previous) {
        if (staged.getAttachments() == null || previous.getAttachments() == null) return;
        Map<String, RoadmapActivityAttachment> oldById = attachmentMap(previous.getAttachments());
        for (RoadmapActivityAttachment attachment : staged.getAttachments()) {
            if (attachment.getRequiredVideoResourceIds() != null) continue;
            RoadmapActivityAttachment old = oldById.get(attachment.getLogicalActivityId());
            if (old != null && java.util.Objects.equals(old.getAssetId(), attachment.getAssetId())
                    && old.getScope() == attachment.getScope()
                    && java.util.Objects.equals(old.getNodeId(), attachment.getNodeId()))
                attachment.setRequiredVideoResourceIds(old.getRequiredVideoResourceIds());
        }
    }

    private List<String> patchedAttachmentIdsSince(String base, RoadmapPublishedCurrent current) {
        List<RoadmapPublishedCurrent.OutboxEntry> entries = current.getOutboxEntries();
        if (entries == null || base == null) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        int baseIndex = -1;
        for (int i = 0; i < entries.size(); i++) if (java.util.Objects.equals(entries.get(i).getPublishedEventId(), base)) baseIndex = i;
        if (baseIndex < 0) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        java.util.Set<String> ids = new java.util.LinkedHashSet<>();
        for (int i = baseIndex + 1; i < entries.size(); i++) {
            var entry = entries.get(i);
            if (!"ACTIVITY_PATCH".equals(entry.getEventType())) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
            if (entry.getChanges() != null) entry.getChanges().stream()
                    .filter(change -> "ACTIVITY_UPDATED".equals(change.getType()))
                    .map(RoadmapPublishEvent.Change::getLogicalId).filter(java.util.Objects::nonNull).forEach(ids::add);
        }
        return List.copyOf(ids);
    }

    private Map<String, RoadmapActivityAttachment> attachmentMap(List<RoadmapActivityAttachment> attachments) {
        return (attachments == null ? List.<RoadmapActivityAttachment>of() : attachments).stream()
                .filter(a -> a.getLogicalActivityId() != null).collect(java.util.stream.Collectors.toMap(
                        RoadmapActivityAttachment::getLogicalActivityId, a -> a, (a, b) -> a));
    }

    @Scheduled(fixedDelayString = "${app.roadmap.publish-outbox-recovery-interval-ms:5000}")
    public void recoverPublishOutboxRecords() {
        List<RoadmapPublishedCurrent> pending = mongoTemplate.find(
                Query.query(Criteria.where("lastPublishDeliveryStatus").is("PENDING")),
                RoadmapPublishedCurrent.class);
        pending.forEach(this::ensureOutboxEvents);
    }

    /** Metadata projection with the same current-first/legacy-fallback contract as getCurrent. */
    public Map<String, RoadmapPublishedResponse> getCurrentSummaries(List<String> roadmapIds) {
        if (roadmapIds.isEmpty()) return Map.of();
        Query currentQuery = Query.query(Criteria.where("_id").in(roadmapIds));
        currentQuery.fields().include("name").include("description").include("category");
        Map<String, RoadmapPublishedResponse> summaries = new java.util.LinkedHashMap<>();
        mongoTemplate.find(currentQuery, RoadmapPublishedCurrent.class).forEach(value ->
                summaries.put(value.getRoadmapId(), toCurrentResponse(value)));
        List<String> missing = roadmapIds.stream().filter(id -> !summaries.containsKey(id)).toList();
        if (!missing.isEmpty()) {
            Query legacyQuery = Query.query(Criteria.where("roadmapId").in(missing).and("versionNumber").exists(true))
                    .with(Sort.by(Sort.Direction.DESC, "versionNumber"));
            legacyQuery.fields().include("roadmapId").include("name").include("description").include("category");
            mongoTemplate.find(legacyQuery, RoadmapPublishedVersion.class).forEach(value ->
                    summaries.putIfAbsent(value.getRoadmapId(), RoadmapPublishedResponse.builder()
                            .roadmapId(value.getRoadmapId()).name(value.getName()).description(value.getDescription())
                            .category(value.getCategory()).build()));
        }
        List<String> classLegacyIds = roadmapIds.stream().filter(id -> !summaries.containsKey(id)).toList();
        if (!classLegacyIds.isEmpty()) {
            Query query = legacyClassPublishedQuery(classLegacyIds);
            query.fields().include("roadmapId").include("ownerId").include("name").include("description").include("publishedAt");
            Map<String, List<LegacyClassPublishedSnapshot>> candidates = mongoTemplate.find(query, LegacyClassPublishedSnapshot.class)
                    .stream().collect(java.util.stream.Collectors.groupingBy(LegacyClassPublishedSnapshot::getRoadmapId));
            candidates.forEach((id, snapshots) -> {
                if (snapshots.size() == 1) summaries.put(id, legacyClassPublishedResponse(snapshots.getFirst()));
            });
        }
        return summaries;
    }

    public RoadmapPublishedResponse getCurrent(String roadmapId) {
        RoadmapPublishedCurrent current = mongoTemplate.findById(roadmapId, RoadmapPublishedCurrent.class);
        if (current != null) return toCurrentResponse(current);

        // Existing version snapshots are only a read fallback for pre-contract data.
        RoadmapPublishedVersion legacy = mongoTemplate.findOne(
                Query.query(Criteria.where("roadmapId").is(roadmapId).and("versionNumber").exists(true))
                        .with(Sort.by(Sort.Direction.DESC, "versionNumber")), RoadmapPublishedVersion.class);
        if (legacy == null) {
            List<LegacyClassPublishedSnapshot> snapshots = mongoTemplate.find(legacyClassPublishedQuery(List.of(roadmapId)).limit(2),
                    LegacyClassPublishedSnapshot.class);
            if (snapshots.size() != 1) throw new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND);
            return legacyClassPublishedResponse(snapshots.getFirst());
        }
        return RoadmapPublishedResponse.builder().roadmapId(roadmapId)
                .publishEventId(null).checkpointId(legacy.getCheckpointId())
                .checkpointSequence(legacy.getCheckpointSequence()).name(legacy.getName())
                .description(legacy.getDescription()).nodes(legacy.getNodes()).edges(legacy.getEdges())
                .category(legacy.getCategory()).publishedBy(legacy.getPublishedBy())
                .attachments(List.of())
                .publishedAt(legacy.getPublishedAt()).build();
    }

    public List<com.techmap.learning.entity.FlashcardSet> getLegacyClassFlashcards(String roadmapId) {
        if (mongoTemplate.findById(roadmapId, RoadmapPublishedCurrent.class) != null
                || mongoTemplate.exists(Query.query(Criteria.where("roadmapId").is(roadmapId)
                        .and("versionNumber").exists(true)), RoadmapPublishedVersion.class)) {
            return List.of();
        }
        var snapshots = mongoTemplate.find(legacyClassPublishedQuery(List.of(roadmapId)).limit(2), LegacyClassPublishedSnapshot.class);
        return snapshots.size() == 1 && snapshots.getFirst().getFlashcards() != null
                ? snapshots.getFirst().getFlashcards() : List.of();
    }

    private Query legacyClassPublishedQuery(List<String> roadmapIds) {
        return Query.query(Criteria.where("roadmapId").in(roadmapIds)
                .and("_class").is("com.techmap.classes.PublishedVersion")
                .and("publishedAt").ne(null));
    }

    private RoadmapPublishedResponse legacyClassPublishedResponse(LegacyClassPublishedSnapshot snapshot) {
        // Never turn a mutable RoadMap/Draft into Published or fabricate publication/result identities.
        return RoadmapPublishedResponse.builder().roadmapId(snapshot.getRoadmapId())
                .name(snapshot.getName()).description(snapshot.getDescription())
                .nodes(snapshot.getNodes() == null ? List.of() : snapshot.getNodes())
                .edges(snapshot.getEdges() == null ? List.of() : snapshot.getEdges())
                .attachments(List.of()).publishedBy(snapshot.getOwnerId()).publishedAt(snapshot.getPublishedAt()).build();
    }

    private RoadmapPublishedResponse toCurrentResponse(RoadmapPublishedCurrent current) {
        return RoadmapPublishedResponse.builder().roadmapId(current.getRoadmapId())
                .publishEventId(current.getPublishEventId()).checkpointId(current.getCheckpointId())
                .checkpointSequence(current.getCheckpointSequence()).name(current.getName())
                .description(current.getDescription()).nodes(current.getNodes()).edges(current.getEdges())
                .category(current.getCategory()).publishedBy(current.getPublishedBy())
                .attachments(current.getAttachments() == null ? List.of() : current.getAttachments())
                .lastPublishChanges(current.getLastPublishChanges() == null ? List.of() : current.getLastPublishChanges())
                .placementResolutions(current.getPlacementResolutions() == null ? List.of() : current.getPlacementResolutions())
                .publishedAt(current.getPublishedAt()).build();
    }

    private List<com.techmap.roadmap.entity.Node> previouslyPublishedNodes(String roadmapId) {
        try {
            return getCurrent(roadmapId).nodes();
        } catch (AppException exception) {
            if (exception.getErrorCode() == ErrorCode.ROADMAP_VERSION_NOT_FOUND) return List.of();
            throw exception;
        }
    }

    static void appendNewResources(List<RoadmapPublishEvent.Change> changes,
                                   List<com.techmap.roadmap.entity.Node> oldNodes,
                                   List<com.techmap.roadmap.entity.Node> newNodes) {
        var seen = new java.util.HashSet<String>();
        if (oldNodes != null) for (var node : oldNodes) {
            if (node.getResources() == null) continue;
            for (var resource : node.getResources()) seen.add(resource.getResourceId());
        }
        if (newNodes == null) return;
        for (var node : newNodes) {
            if (node.getResources() == null || node.getNodeId() == null) continue;
            for (var resource : node.getResources()) {
                String id = resource.getResourceId();
                if (id == null || id.isBlank() || !seen.add(id)) continue;
                changes.add(RoadmapPublishEvent.Change.builder().type("RESOURCE_PUBLISHED")
                        .logicalId(node.getNodeId()).assetIdAfter(id).build());
            }
        }
    }

    private List<RoadmapPublishEvent.Change> diff(List<com.techmap.roadmap.entity.Node> oldNodes,
            List<com.techmap.roadmap.entity.Edge> oldEdges,
            List<com.techmap.roadmap.entity.Node> newNodes,
            List<com.techmap.roadmap.entity.Edge> newEdges,
            List<com.techmap.roadmap.entity.RoadmapActivityAttachment> newAttachments) {
        oldNodes = oldNodes == null ? List.of() : oldNodes;
        oldEdges = oldEdges == null ? List.of() : oldEdges;
        newNodes = newNodes == null ? List.of() : newNodes;
        newEdges = newEdges == null ? List.of() : newEdges;
        Map<String, com.techmap.roadmap.entity.Node> oldById = oldNodes.stream()
                .filter(node -> node.getNodeId() != null).collect(java.util.stream.Collectors.toMap(
                        com.techmap.roadmap.entity.Node::getNodeId, node -> node, (left, right) -> left));
        Map<String, com.techmap.roadmap.entity.Node> newById = newNodes.stream()
                .filter(node -> node.getNodeId() != null).collect(java.util.stream.Collectors.toMap(
                        com.techmap.roadmap.entity.Node::getNodeId, node -> node, (left, right) -> left));
        List<RoadmapPublishEvent.Change> changes = new java.util.ArrayList<>();
        newById.forEach((id, node) -> {
            var previous = oldById.get(id);
            if (previous == null) changes.add(RoadmapPublishEvent.Change.builder()
                    .type("NODE_ADDED").logicalId(id).titleAfter(node.getLabel()).build());
            else if (!java.util.Objects.equals(previous.getLabel(), node.getLabel())
                    || !java.util.Objects.equals(previous.getContent(), node.getContent())) {
                changes.add(RoadmapPublishEvent.Change.builder().type("NODE_UPDATED").logicalId(id)
                        .titleBefore(previous.getLabel()).titleAfter(node.getLabel()).build());
            }
        });
        oldById.forEach((id, node) -> {
            if (!newById.containsKey(id)) changes.add(RoadmapPublishEvent.Change.builder()
                    .type("NODE_REMOVED").logicalId(id).titleBefore(node.getLabel()).build());
        });
        Map<String, com.techmap.roadmap.entity.Edge> oldEdgesById = oldEdges.stream()
                .filter(edge -> edge.getEdgeId() != null).collect(java.util.stream.Collectors.toMap(
                        com.techmap.roadmap.entity.Edge::getEdgeId, edge -> edge, (left, right) -> left));
        Map<String, com.techmap.roadmap.entity.Edge> newEdgesById = newEdges.stream()
                .filter(edge -> edge.getEdgeId() != null).collect(java.util.stream.Collectors.toMap(
                        com.techmap.roadmap.entity.Edge::getEdgeId, edge -> edge, (left, right) -> left));
        newEdgesById.forEach((id, edge) -> {
            var previous = oldEdgesById.get(id);
            if (previous == null) changes.add(RoadmapPublishEvent.Change.builder()
                    .type("EDGE_ADDED").logicalId(id).build());
            else if (!java.util.Objects.equals(previous.getSource(), edge.getSource())
                    || !java.util.Objects.equals(previous.getTarget(), edge.getTarget())) {
                changes.add(RoadmapPublishEvent.Change.builder().type("EDGE_UPDATED").logicalId(id).build());
            }
        });
        oldEdgesById.keySet().stream().filter(id -> !newEdgesById.containsKey(id))
                .forEach(id -> changes.add(RoadmapPublishEvent.Change.builder()
                        .type("EDGE_REMOVED").logicalId(id).build()));
        if (oldById.isEmpty() && !newById.isEmpty()) {
            return List.of(RoadmapPublishEvent.Change.builder().type("ROADMAP_PUBLISHED").build());
        }
        return List.copyOf(changes);
    }

    private List<RoadmapPublishEvent.Change> diffAttachments(List<RoadmapPublishEvent.Change> existing,
            List<com.techmap.roadmap.entity.RoadmapActivityAttachment> oldAttachments,
            List<com.techmap.roadmap.entity.RoadmapActivityAttachment> newAttachments) {
        Map<String, com.techmap.roadmap.entity.RoadmapActivityAttachment> oldById = (oldAttachments == null ? List.<com.techmap.roadmap.entity.RoadmapActivityAttachment>of() : oldAttachments)
                .stream().filter(a -> a.getLogicalActivityId() != null).collect(java.util.stream.Collectors.toMap(
                        com.techmap.roadmap.entity.RoadmapActivityAttachment::getLogicalActivityId, a -> a, (a, b) -> a));
        Map<String, com.techmap.roadmap.entity.RoadmapActivityAttachment> newById = (newAttachments == null ? List.<com.techmap.roadmap.entity.RoadmapActivityAttachment>of() : newAttachments)
                .stream().filter(a -> a.getLogicalActivityId() != null).collect(java.util.stream.Collectors.toMap(
                        com.techmap.roadmap.entity.RoadmapActivityAttachment::getLogicalActivityId, a -> a, (a, b) -> a));
        List<RoadmapPublishEvent.Change> result = new java.util.ArrayList<>(existing);
        newById.forEach((id, value) -> {
            var previous = oldById.get(id);
            if (previous == null) result.add(RoadmapPublishEvent.Change.builder().type("ACTIVITY_ADDED").logicalId(id)
                    .titleAfter(assetTitle(value.getAssetType(), value.getAssetId())).build());
            else if (!java.util.Objects.equals(previous.getAssetId(), value.getAssetId())
                    || previous.getAssetType() != value.getAssetType()
                    || previous.getScope() != value.getScope() || !java.util.Objects.equals(previous.getNodeId(), value.getNodeId())) {
                result.add(RoadmapPublishEvent.Change.builder().type("ACTIVITY_UPDATED").logicalId(id)
                        .titleBefore(assetTitle(previous.getAssetType(), previous.getAssetId()))
                        .titleAfter(assetTitle(value.getAssetType(), value.getAssetId())).build());
            }
        });
        oldById.keySet().stream().filter(id -> !newById.containsKey(id)).forEach(id -> {
            var removed = oldById.get(id);
            result.add(RoadmapPublishEvent.Change.builder().type("ACTIVITY_REMOVED").logicalId(id)
                    .titleBefore(assetTitle(removed.getAssetType(), removed.getAssetId())).build());
        });
        return List.copyOf(result);
    }

    public RoadmapVersionResponse getLatest(String roadmapId) {
        RoadmapPublishedVersion version = mongoTemplate.findOne(
                Query.query(Criteria.where("roadmapId").is(roadmapId).and("versionNumber").exists(true))
                        .with(Sort.by(Sort.Direction.DESC, "versionNumber")),
                RoadmapPublishedVersion.class);
        if (version == null) throw new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND);
        return toResponse(version);
    }

    public RoadmapVersionResponse getVersion(String roadmapId, String versionId) {
        RoadmapPublishedVersion version = mongoTemplate.findOne(
                Query.query(Criteria.where("_id").is(versionId).and("roadmapId").is(roadmapId)
                        .and("versionNumber").exists(true)),
                RoadmapPublishedVersion.class);
        if (version == null) throw new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND);
        return toResponse(version);
    }

    private void awaitRequestedCheckpoint(String roadmapId, String publishRequestId, String requestKey) {
        String statusKey = statusKey(roadmapId, publishRequestId);
        redisTemplate.delete(statusKey);
        try {
            Long subscribers = redisTemplate.convertAndSend(CHECKPOINT_REQUEST_CHANNEL,
                    objectMapper.writeValueAsString(Map.of(
                            "roadmapId", roadmapId,
                            "publishRequestId", publishRequestId)));
            if (subscribers == null || subscribers == 0) {
                throw new AppException(ErrorCode.DRAFT_CHECKPOINT_NOT_CONFIRMED);
            }
        } catch (AppException e) {
            throw e;
        } catch (Exception e) {
            log.error("Could not request Draft checkpoint for roadmap {}", roadmapId, e);
            throw new AppException(ErrorCode.DRAFT_CHECKPOINT_NOT_CONFIRMED);
        }

        long deadline = System.nanoTime() + Duration.ofMillis(checkpointTimeoutMs).toNanos();
        while (System.nanoTime() < deadline) {
            if (mongoTemplate.exists(Query.query(Criteria.where("_id").is(requestKey)),
                    RoadmapDraftCheckpoint.class)) return;

            String status = redisTemplate.opsForValue().get(statusKey);
            if (status != null) {
                try {
                    String state = objectMapper.readTree(status).path("status").asText();
                    if ("FAILED".equals(state) || "NO_ACTIVE_DOCUMENT".equals(state)) {
                        throw new AppException(ErrorCode.DRAFT_CHECKPOINT_NOT_CONFIRMED);
                    }
                } catch (AppException e) {
                    throw e;
                } catch (Exception e) {
                    log.warn("Ignoring malformed checkpoint status for request {}", publishRequestId);
                }
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AppException(ErrorCode.DRAFT_CHECKPOINT_NOT_CONFIRMED);
            }
        }
        throw new AppException(ErrorCode.DRAFT_CHECKPOINT_NOT_CONFIRMED);
    }

    @Scheduled(fixedDelayString = "${app.roadmap.checkpoint-cleanup-interval-ms:3600000}")
    public void cleanupExpiredStagingCheckpoints() {
        Instant cutoff = Instant.now().minus(Duration.ofHours(stagingRetentionHours));
        var result = mongoTemplate.remove(
                Query.query(Criteria.where("createdAt").lt(cutoff)), RoadmapDraftCheckpoint.class);
        if (result.getDeletedCount() > 0) {
            log.info("Removed {} expired unpublished Draft checkpoints", result.getDeletedCount());
        }
    }

    private RoadmapVersionResponse toResponse(RoadmapPublishedVersion version) {
        return RoadmapVersionResponse.builder()
                .roadmapId(version.getRoadmapId())
                .roadmapVersionId(version.getId())
                .versionNumber(version.getVersionNumber())
                .checkpointId(version.getCheckpointId())
                .checkpointSequence(version.getCheckpointSequence())
                .name(version.getName())
                .description(version.getDescription())
                .nodes(version.getNodes())
                .edges(version.getEdges())
                .category(version.getCategory())
                .publishedBy(version.getPublishedBy())
                .publishedAt(version.getPublishedAt())
                .build();
    }

    private String requestKey(String roadmapId, String publishRequestId) {
        return roadmapId + ":" + publishRequestId;
    }

    private String statusKey(String roadmapId, String publishRequestId) {
        return "roadmap:checkpoint-request-status:" + roadmapId + ":" + publishRequestId;
    }
}
