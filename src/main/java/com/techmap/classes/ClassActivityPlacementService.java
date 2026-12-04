package com.techmap.classes;

import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.query.Update;

@Service
@RequiredArgsConstructor
public class ClassActivityPlacementService {
    private final MongoTemplate mongo;
    private final ClassRoadmapAllocationService allocations;
    private final RoadmapVersionService versions;

    public ClassActivityPlacement place(String classId, String allocationId,
            ClassActivityPlacementRequest request, String teacherId) {
        return place(classId, allocationId, request, teacherId, null);
    }

    public ClassActivityPlacement placeCreated(String classId, String allocationId,
            ClassActivityPlacementRequest request, String teacherId, String requestFingerprint) {
        return place(classId, allocationId, request, teacherId, requestFingerprint);
    }

    private ClassActivityPlacement place(String classId, String allocationId,
            ClassActivityPlacementRequest request, String teacherId, String requestFingerprint) {
        ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        if (request.requestId() == null || request.requestId().isBlank())
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        boolean roadmapScope = request.scope() == RoadmapActivityAttachment.Scope.ROADMAP && request.nodeId() == null;
        boolean nodeScope = request.scope() == RoadmapActivityAttachment.Scope.NODE
                && request.assetType() == RoadmapActivityAttachment.AssetType.QUIZ && request.nodeId() != null;
        if (!roadmapScope && !nodeScope)
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        String placementId = placementId(allocationId, request.requestId());
        ClassActivityPlacement replay = mongo.findById(placementId, ClassActivityPlacement.class);
        if (replay != null) return requireSameCreateRequest(replay, request, allocationId, teacherId, requestFingerprint);
        ClassActivityPlacement requestReplay = mongo.findOne(Query.query(Criteria.where("allocationId").is(allocationId)
                .and("creationRequestId").is(request.requestId())), ClassActivityPlacement.class);
        if (requestReplay != null) return requireSameCreateRequest(requestReplay, request, allocationId, teacherId, requestFingerprint);
        ClassActivityPlacement eventReplay = mongo.findOne(Query.query(Criteria.where("allocationId").is(allocationId)
                .and("events.requestId").is(request.requestId())), ClassActivityPlacement.class);
        if (eventReplay != null) {
            if (eventReplay.getAssetType() != request.assetType()
                    || eventReplay.getScope() != request.scope()
                    || !Objects.equals(eventReplay.getNodeId(), request.nodeId())
                    || !Objects.equals(eventReplay.getAssetId(), request.assetId())
                    || !Objects.equals(eventReplay.getCreatedBy(), teacherId))
                throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
            return eventReplay;
        }
        var published = versions.getCurrent(allocation.getRoadmapId());
        if (nodeScope && (published.nodes() == null || published.nodes().stream()
                .noneMatch(node -> Objects.equals(node.getNodeId(), request.nodeId())))) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        assertOwnedSupportedAsset(request.assetType(), request.assetId(), teacherId);
        if (requestFingerprint == null && !ClassActivityPublication.isPublished(mongo, published, request.assetType(), request.assetId()))
            throw new AppException(request.assetType() == RoadmapActivityAttachment.AssetType.ASSIGNMENT
                    ? ErrorCode.CLASS_ASSIGNMENT_NOT_PUBLISHED : ErrorCode.CANNOT_ACCESS_RESOURCE);
        Query sameNodeQuiz = nodeScope ? Query.query(Criteria.where("allocationId").is(allocationId)
                .and("scope").is(RoadmapActivityAttachment.Scope.NODE).and("nodeId").is(request.nodeId())
                .and("assetType").is(RoadmapActivityAttachment.AssetType.QUIZ).and("assetId").is(request.assetId())
                .and("overridesSharedActivity").ne(true)) : null;
        if (nodeScope) {
            ClassActivityPlacement existing = mongo.findOne(sameNodeQuiz, ClassActivityPlacement.class);
            if (existing != null) {
                if (existing.isActive()) return recordDuplicateNodeQuizRequest(existing, request.requestId(), teacherId);
                Instant now = Instant.now();
                var event = placementEvent(request.requestId(), "PLACEMENT_RESTORED", existing.getAssetId(),
                        existing.getAssetId(), teacherId, now, "PENDING");
                ClassActivityPlacement restored = mongo.findAndModify(Query.query(Criteria.where("_id").is(existing.getId())
                                .and("allocationId").is(allocationId).and("active").is(false)),
                        new Update().set("active", true).set("updatedAt", now).push("events", event),
                        FindAndModifyOptions.options().returnNew(true), ClassActivityPlacement.class);
                if (restored != null) return restored;
                ClassActivityPlacement winner = mongo.findById(existing.getId(), ClassActivityPlacement.class);
                if (winner != null && winner.isActive()) return winner;
                throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
            }
        }
        String newPlacementId = nodeScope && requestFingerprint == null
                ? nodeQuizPlacementId(allocationId, request.nodeId(), request.assetId()) : placementId;
        ClassActivityPlacement placement = ClassActivityPlacement.builder().id(newPlacementId).allocationId(allocationId)
                .creationRequestId(request.requestId())
                .creationRequestFingerprint(requestFingerprint)
                .logicalActivityId(UUID.randomUUID().toString())
                .roadmapId(allocation.getRoadmapId()).scope(request.scope())
                .nodeId(request.scope() == RoadmapActivityAttachment.Scope.NODE ? request.nodeId() : null)
                .assetType(request.assetType()).assetId(request.assetId())
                .position(request.position() == null ? 0 : request.position()).createdBy(teacherId)
                .createdAt(Instant.now()).updatedAt(Instant.now()).active(true).events(List.of()).build();
        try { return mongo.insert(placement); }
        catch (org.springframework.dao.DuplicateKeyException replayRace) {
            ClassActivityPlacement winner = mongo.findById(newPlacementId, ClassActivityPlacement.class);
            if (winner != null && Objects.equals(winner.getAllocationId(), allocationId)
                    && winner.getScope() == request.scope() && winner.getAssetType() == request.assetType()
                    && Objects.equals(winner.getNodeId(), request.nodeId()) && Objects.equals(winner.getAssetId(), request.assetId())
                    && Objects.equals(winner.getCreatedBy(), teacherId)) {
                return nodeScope ? recordDuplicateNodeQuizRequest(winner, request.requestId(), teacherId)
                        : requireSameCreateRequest(winner, request, allocationId, teacherId, requestFingerprint);
            }
            throw replayRace;
        }
    }

    public ClassActivityPlacement removeNodeQuiz(String classId, String allocationId, String placementId, String teacherId) {
        ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        Query placementQuery = Query.query(removablePlacement(placementId, allocationId));
        ClassActivityPlacement current = mongo.findOne(placementQuery, ClassActivityPlacement.class);
        if (current == null) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        if (!current.isActive()) return current;
        Instant now = Instant.now();
        var event = placementEvent(UUID.randomUUID().toString(), "PLACEMENT_REMOVED", current.getAssetId(),
                null, teacherId, now, "PENDING");
        Query activePlacementQuery = Query.query(removablePlacement(placementId, allocationId).and("active").is(true));
        ClassActivityPlacement saved = mongo.findAndModify(activePlacementQuery,
                new Update().set("active", false).set("updatedAt", now).push("events", event),
                FindAndModifyOptions.options().returnNew(true), ClassActivityPlacement.class);
        if (saved != null) return saved;
        ClassActivityPlacement raced = mongo.findOne(placementQuery, ClassActivityPlacement.class);
        if (raced != null && !raced.isActive()) return raced;
        throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
    }

    private Criteria removablePlacement(String placementId, String allocationId) {
        return Criteria.where("_id").is(placementId).and("allocationId").is(allocationId)
                .and("overridesSharedActivity").ne(true).orOperator(
                        Criteria.where("scope").is(RoadmapActivityAttachment.Scope.NODE)
                                .and("assetType").is(RoadmapActivityAttachment.AssetType.QUIZ),
                        Criteria.where("scope").is(RoadmapActivityAttachment.Scope.ROADMAP)
                                .and("assetType").in(RoadmapActivityAttachment.AssetType.QUIZ,
                                        RoadmapActivityAttachment.AssetType.FLASHCARD,
                                        RoadmapActivityAttachment.AssetType.ASSIGNMENT));
    }

    private ClassActivityPlacement recordDuplicateNodeQuizRequest(ClassActivityPlacement placement, String requestId, String teacherId) {
        Instant now = Instant.now();
        var event = placementEvent(requestId, "PLACEMENT_ASSIGNMENT_NOOP", placement.getAssetId(),
                placement.getAssetId(), teacherId, now, "NOOP");
        ClassActivityPlacement saved = mongo.findAndModify(Query.query(Criteria.where("_id").is(placement.getId())
                        .and("active").is(true)), new Update().set("updatedAt", now).push("events", event),
                FindAndModifyOptions.options().returnNew(true), ClassActivityPlacement.class);
        if (saved != null) return saved;
        ClassActivityPlacement winner = mongo.findById(placement.getId(), ClassActivityPlacement.class);
        return winner == null ? placement : winner;
    }

    private ClassActivityPlacement.ChangeEvent placementEvent(String requestId, String eventType, String oldAssetId,
            String newAssetId, String teacherId, Instant now, String deliveryStatus) {
        return ClassActivityPlacement.ChangeEvent.builder().requestId(requestId).eventType(eventType)
                .oldAssetId(oldAssetId).newAssetId(newAssetId).actorId(teacherId).createdAt(now)
                .deliveryStatus(deliveryStatus).build();
    }

    public ClassActivityPlacement replaceAsset(String classId, String allocationId, String placementId,
            PatchClassActivityPlacementRequest request, String teacherId) {
        ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        Query placementQuery = Query.query(Criteria.where("_id").is(placementId)
                .and("allocationId").is(allocationId).and("active").is(true));
        ClassActivityPlacement current = mongo.findOne(placementQuery, ClassActivityPlacement.class);
        if (current == null) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        if (current.getEvents() != null && current.getEvents().stream()
                .anyMatch(event -> Objects.equals(event.getRequestId(), request.requestId()))) return current;
        Instant currentRevision = current.getUpdatedAt() == null ? current.getCreatedAt() : current.getUpdatedAt();
        if (!Objects.equals(current.getAssetId(), request.expectedAssetId())
                || !Objects.equals(currentRevision, request.expectedUpdatedAt())) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        var published = versions.getCurrent(allocation.getRoadmapId());
        if (current.getScope() == RoadmapActivityAttachment.Scope.NODE
                && (published.nodes() == null || published.nodes().stream()
                .noneMatch(node -> Objects.equals(node.getNodeId(), current.getNodeId())))) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        assertOwnedSupportedAsset(current.getAssetType(), request.newAssetId(), teacherId);
        Instant now = Instant.now();
        var event = ClassActivityPlacement.ChangeEvent.builder().requestId(request.requestId())
                .eventType("PLACEMENT_ASSET_REPLACED").oldAssetId(current.getAssetId())
                .newAssetId(request.newAssetId()).actorId(teacherId).createdAt(now).deliveryStatus("PENDING").build();
        Update update = new Update().set("assetId", request.newAssetId()).set("updatedAt", now)
                .push("events", event);
        String revisionField = current.getUpdatedAt() == null ? "createdAt" : "updatedAt";
        ClassActivityPlacement saved = mongo.findAndModify(Query.query(Criteria.where("_id").is(placementId)
                        .and("allocationId").is(allocationId).and("assetId").is(request.expectedAssetId())
                        .and(revisionField).is(request.expectedUpdatedAt()).and("active").is(true)), update, FindAndModifyOptions.options().returnNew(true),
                ClassActivityPlacement.class);
        if (saved == null) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        return saved;
    }

    public ClassActivityPlacement overridePublishedActivity(String classId, String allocationId,
            String logicalActivityId, OverridePublishedActivityRequest request, String teacherId) {
        ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        var published = versions.getCurrent(allocation.getRoadmapId());
        Query existingQuery = Query.query(Criteria.where("allocationId").is(allocationId)
                .and("logicalActivityId").is(logicalActivityId).and("overridesSharedActivity").is(true)
                .and("active").is(true));
        ClassActivityPlacement existing = mongo.findOne(existingQuery, ClassActivityPlacement.class);
        if (existing != null && existing.getEvents() != null && existing.getEvents().stream()
                .anyMatch(event -> Objects.equals(event.getRequestId(), request.requestId()))) return existing;
        if (!Objects.equals(published.publishEventId(), request.expectedPublishEventId()))
            throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        RoadmapActivityAttachment shared = published.attachments() == null ? null : published.attachments().stream()
                .filter(item -> Objects.equals(logicalActivityId, item.getLogicalActivityId()))
                .findFirst().orElse(null);
        if (shared == null || shared.getAssetType() != request.assetType()
                || !Objects.equals(shared.getAssetId(), request.expectedAssetId())) {
            throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        }
        if (shared.getScope() == RoadmapActivityAttachment.Scope.NODE && (shared.getNodeId() == null || published.nodes() == null
                || published.nodes().stream().noneMatch(node -> Objects.equals(shared.getNodeId(), node.getNodeId())))) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        assertOwnedSupportedAsset(request.assetType(), request.newAssetId(), teacherId);
        Instant now = Instant.now();
        if (existing != null) {
            if (!Objects.equals(existing.getAssetId(), request.expectedAssetId()))
                throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
            var event = ClassActivityPlacement.ChangeEvent.builder().requestId(request.requestId())
                    .eventType("SHARED_ACTIVITY_OVERRIDDEN").oldAssetId(existing.getAssetId())
                    .newAssetId(request.newAssetId()).actorId(teacherId).createdAt(now).deliveryStatus("PENDING").build();
            ClassActivityPlacement saved = mongo.findAndModify(Query.query(Criteria.where("_id").is(existing.getId())
                            .and("assetId").is(request.expectedAssetId()).and("active").is(true)),
                    new Update().set("assetId", request.newAssetId()).set("updatedAt", now).push("events", event),
                    FindAndModifyOptions.options().returnNew(true), ClassActivityPlacement.class);
            if (saved == null) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
            return saved;
        }
        var event = ClassActivityPlacement.ChangeEvent.builder().requestId(request.requestId())
                .eventType("SHARED_ACTIVITY_OVERRIDDEN").oldAssetId(request.expectedAssetId())
                .newAssetId(request.newAssetId()).actorId(teacherId).createdAt(now).deliveryStatus("PENDING").build();
        ClassActivityPlacement override = ClassActivityPlacement.builder().allocationId(allocationId)
                // Mongo's _id index makes the first override atomic even when two first-write requests race.
                .id(overrideId(allocationId, logicalActivityId))
                .logicalActivityId(logicalActivityId).overridesSharedActivity(true).roadmapId(allocation.getRoadmapId())
                .scope(shared.getScope()).nodeId(shared.getNodeId()).assetType(shared.getAssetType())
                .assetId(request.newAssetId()).position(shared.getPosition()).createdBy(teacherId)
                .createdAt(now).updatedAt(now).active(true).events(new java.util.ArrayList<>(List.of(event))).build();
        try { return mongo.insert(override); }
        catch (org.springframework.dao.DuplicateKeyException race) {
            throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        }
    }

    public List<ClassActivityPlacement> listForTeacher(String classId, String allocationId, String teacherId) {
        ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return applyPublishedResolutions(mongo.find(Query.query(Criteria.where("allocationId").is(allocationId).and("active").is(true)),
                ClassActivityPlacement.class), allocation.getRoadmapId(), allocationId);
    }

    public List<ClassActivityPlacement> listForLearner(String classId, String allocationId, String studentId) {
        ClassRoadmapAllocation allocation = allocations.requireLearnerAllocation(allocationId, studentId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return applyPublishedResolutions(mongo.find(Query.query(Criteria.where("allocationId").is(allocationId).and("active").is(true)),
                ClassActivityPlacement.class), allocation.getRoadmapId(), allocationId).stream()
                .filter(item -> ClassActivityPublication.isUsableInAllocation(mongo,
                        item.getAssetType(), item.getAssetId())).toList();
    }

    private List<ClassActivityPlacement> applyPublishedResolutions(List<ClassActivityPlacement> placements,
            String roadmapId, String allocationId) {
        RoadmapPublishedCurrent current = mongo.findById(roadmapId, RoadmapPublishedCurrent.class);
        if (current == null || current.getPlacementResolutions() == null || current.getPlacementResolutions().isEmpty()) return placements;
        var byPlacement = current.getPlacementResolutions().stream().filter(r -> Objects.equals(allocationId, r.getAllocationId()))
                .collect(java.util.stream.Collectors.toMap(RoadmapPublishedCurrent.PlacementResolution::getPlacementId, r -> r, (a, b) -> b));
        return placements.stream().map(placement -> {
            var resolution = byPlacement.get(placement.getId());
            if (resolution == null) return placement;
            if ("HIDE".equals(resolution.getAction())) return null;
            if ("MOVE_TO_NODE".equals(resolution.getAction())) {
                placement.setScope(RoadmapActivityAttachment.Scope.NODE); placement.setNodeId(resolution.getTargetNodeId());
            }
            return placement;
        }).filter(Objects::nonNull).toList();
    }

    private void assertOwnedSupportedAsset(RoadmapActivityAttachment.AssetType type, String assetId, String userId) {
        boolean owned = switch (type) {
            case QUIZ -> { Quiz asset = mongo.findById(assetId, Quiz.class); yield asset != null && Objects.equals(userId, asset.getTeacherId()); }
            case ASSIGNMENT -> { Assignment asset = mongo.findById(assetId, Assignment.class); yield asset != null && Objects.equals(userId, asset.getTeacherId()); }
            case FLASHCARD -> { FlashcardSet asset = mongo.findById(assetId, FlashcardSet.class); yield asset != null && Objects.equals(userId, asset.getTeacherId()); }
        };
        if (!owned) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
    }

    private String overrideId(String allocationId, String logicalActivityId) {
        return UUID.nameUUIDFromBytes((allocationId + "\u0000" + logicalActivityId)
                .getBytes(StandardCharsets.UTF_8)).toString();
    }

    private String nodeQuizPlacementId(String allocationId, String nodeId, String assetId) {
        return UUID.nameUUIDFromBytes((allocationId + "\u0000node-quiz\u0000" + nodeId + "\u0000" + assetId)
                .getBytes(StandardCharsets.UTF_8)).toString();
    }

    private String placementId(String allocationId, String requestId) {
        return UUID.nameUUIDFromBytes((allocationId + "\u0000create\u0000" + requestId)
                .getBytes(StandardCharsets.UTF_8)).toString();
    }

    public ClassActivityPlacement findCreateReplay(String allocationId, String requestId,
            RoadmapActivityAttachment.AssetType assetType, String nodeId, String teacherId, String requestFingerprint) {
        ClassActivityPlacement existing = mongo.findById(placementId(allocationId, requestId), ClassActivityPlacement.class);
        if (existing == null) return null;
        if (!Objects.equals(existing.getCreationRequestId(), requestId)
                || !Objects.equals(existing.getAllocationId(), allocationId)
                || existing.getAssetType() != assetType
                || existing.getScope() != RoadmapActivityAttachment.Scope.NODE
                || !Objects.equals(existing.getNodeId(), nodeId)
                || !Objects.equals(existing.getCreationRequestFingerprint(), requestFingerprint)
                || !Objects.equals(existing.getCreatedBy(), teacherId))
            throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        return existing;
    }

    private ClassActivityPlacement requireSameCreateRequest(ClassActivityPlacement existing,
            ClassActivityPlacementRequest request, String allocationId, String teacherId, String requestFingerprint) {
        boolean same = Objects.equals(existing.getCreationRequestId(), request.requestId())
                && Objects.equals(existing.getAllocationId(), allocationId)
                && existing.getAssetType() == request.assetType()
                && Objects.equals(existing.getAssetId(), request.assetId())
                && existing.getScope() == request.scope()
                && Objects.equals(existing.getNodeId(), request.nodeId())
                && Objects.equals(existing.getCreationRequestFingerprint(), requestFingerprint)
                && existing.getPosition() == (request.position() == null ? 0 : request.position())
                && Objects.equals(existing.getCreatedBy(), teacherId);
        if (!same) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        return existing;
    }
}
