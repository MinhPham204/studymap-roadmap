package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.config.aop.context.RoadmapContext;
import com.techmap.roadmap.dto.request.roadmap.DuplicateRoadmapRequest;
import com.techmap.roadmap.dto.response.roadmap.CreateRoadMapResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapDuplicateRequest;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ECreationSource;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.PaymentRestClient;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

@Service
@RequiredArgsConstructor
public class RoadmapDuplicationService {
    private final RoadMapRepository roadmaps;
    private final MongoTemplate mongo;
    private final RoadmapDraftService drafts;
    private final RoadmapVersionService published;
    private final RoadmapFileReferenceClient fileReferences;
    private final PaymentRestClient paymentRestClient;

    public CreateRoadMapResponse duplicate(String sourceRoadmapId, DuplicateRoadmapRequest request, String userId) {
        if (request == null || request.name() == null || request.name().isBlank()
                || !("DRAFT".equalsIgnoreCase(request.source()) || "PUBLISHED".equalsIgnoreCase(request.source()))) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        RoadMap source = RoadmapContext.getRoadmap();
        if (source == null || !sourceRoadmapId.equals(source.getId())) {
            throw new AppException(ErrorCode.ROADMAP_NOT_EXISTED);
        }
        boolean canEdit = Objects.equals(source.getOwnerId(), userId) || source.getPermissions() != null
                && source.getPermissions().stream().filter(permission -> Objects.equals(permission.getUserId(), userId))
                .map(com.techmap.roadmap.entity.RoadMapAccessPermission::getPermission)
                .anyMatch(permission -> permission == ERoadMapPermission.EDIT || permission == ERoadMapPermission.OWNER);
        if (!canEdit) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        String requestKey = requestKey(sourceRoadmapId, userId, request.requestId());
        RoadmapDuplicateRequest priorRequest = mongo.findById(requestKey, RoadmapDuplicateRequest.class);
        if (priorRequest != null) {
            if (!Objects.equals(priorRequest.getRequestedName(), request.name().trim())
                    || !Objects.equals(priorRequest.getRequestedSource(), request.source().toUpperCase())
                    || !Objects.equals(priorRequest.getRequestedCheckpointId(), request.expectedCheckpointId())
                    || !Objects.equals(priorRequest.getRequestedCheckpointSequence(), request.expectedCheckpointSequence())) {
                throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
            }
            if ("COMPLETED".equals(priorRequest.getStatus()) && priorRequest.getResponse() != null) {
                return priorRequest.getResponse();
            }
            throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        }
        List<Node> sourceNodes;
        List<Edge> sourceEdges;
        List<RoadmapActivityAttachment> sourceAttachments;
        String description;
        if ("DRAFT".equalsIgnoreCase(request.source())) {
            RoadmapDraft draft = drafts.requireDraft(sourceRoadmapId);
            if (request.expectedCheckpointSequence() == null
                    || request.expectedCheckpointSequence() != draft.getCheckpointSequence()
                    || !Objects.equals(request.expectedCheckpointId(), draft.getCheckpointId())) {
                throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
            }
            sourceNodes = draft.getNodes();
            sourceEdges = draft.getEdges();
            sourceAttachments = draft.getAttachments();
            description = draft.getDescription();
        } else {
            RoadmapPublishedResponse snapshot = published.getCurrent(sourceRoadmapId);
            sourceNodes = snapshot.nodes();
            sourceEdges = snapshot.edges();
            sourceAttachments = snapshot.attachments();
            description = snapshot.description();
        }

        var limits = paymentRestClient.getPlanLimits();
        long currentPeriodCount = limits.periodId() == null || limits.periodId().isBlank()
                ? roadmaps.countByOwnerIdAndIsDeletedFalse(userId)
                : roadmaps.countByOwnerIdAndCreationPeriodId(userId, limits.periodId());
        if (limits.maxRoadmaps() >= 0 && currentPeriodCount >= limits.maxRoadmaps()) {
            throw new AppException(ErrorCode.ROADMAP_LIMIT_EXCEEDED);
        }
        String quotaOperationId = UUID.randomUUID().toString();

        Map<String, String> nodeIds = new HashMap<>();
        for (Node node : safe(sourceNodes)) {
            if (node.getNodeId() == null || node.getNodeId().isBlank() || nodeIds.containsKey(node.getNodeId())) {
                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
            }
            nodeIds.put(node.getNodeId(), UUID.randomUUID().toString());
        }
        List<Node> copiedNodes = safe(sourceNodes).stream().map(node -> Node.builder()
                .nodeId(nodeIds.get(node.getNodeId())).label(node.getLabel()).content(node.getContent())
                .nodeType(node.getNodeType()).style(node.getStyle() == null ? null : new HashMap<>(node.getStyle()))
                .resources(node.getResources() == null ? new ArrayList<>() : node.getResources().stream()
                        .map(resource -> com.techmap.roadmap.entity.ResourceNode.builder()
                                .resourceId(UUID.randomUUID().toString()).fileId(resource.getFileId())
                                .title(resource.getTitle()).url(resource.getUrl()).kind(resource.getKind())
                                .purpose(resource.getPurpose()).required(resource.getRequired()).order(resource.getOrder())
                                .build())
                        .toList())
                .build()).toList();
        List<Edge> copiedEdges = safe(sourceEdges).stream().map(edge -> {
            String newSource = nodeIds.get(edge.getSource());
            String newTarget = nodeIds.get(edge.getTarget());
            if (newSource == null || newTarget == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
            return Edge.builder().edgeId(UUID.randomUUID().toString()).source(newSource).target(newTarget)
                    .style(edge.getStyle() == null ? null : new HashMap<>(edge.getStyle())).build();
        }).toList();
        List<RoadmapActivityAttachment> copiedAttachments = safe(sourceAttachments).stream().map(attachment -> {
            String newNodeId = attachment.getScope() == RoadmapActivityAttachment.Scope.NODE
                    ? nodeIds.get(attachment.getNodeId()) : null;
            if (attachment.getScope() == RoadmapActivityAttachment.Scope.NODE && newNodeId == null) {
                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
            }
            return RoadmapActivityAttachment.builder()
                    .logicalActivityId(UUID.randomUUID().toString())
                    .scope(attachment.getScope()).nodeId(newNodeId)
                    .assetType(attachment.getAssetType()).assetId(attachment.getAssetId())
                    .position(attachment.getPosition()).build();
        }).toList();

        RoadMap duplicate = RoadMap.builder().ownerId(userId).creationPeriodId(limits.periodId()).name(request.name().trim())
                .description(description == null ? "" : description)
                .scope(EAccessStatusRoadmap.GROUP).creationSource(ECreationSource.MANUAL)
                .imageUrl(source.getImageUrl()).category(source.getCategory())
                .nodes(new ArrayList<>(copiedNodes)).edges(new ArrayList<>(copiedEdges))
                .resources(new ArrayList<>()).permissions(new ArrayList<>()).build();
        RoadmapDuplicateRequest receipt = RoadmapDuplicateRequest.builder().id(requestKey).status("PENDING")
                .sourceRoadmapId(sourceRoadmapId).actorId(userId).requestedName(request.name().trim())
                .requestedSource(request.source().toUpperCase()).requestedCheckpointId(request.expectedCheckpointId())
                .requestedCheckpointSequence(request.expectedCheckpointSequence()).createdAt(Instant.now()).build();
        try {
            mongo.insert(receipt);
        } catch (DuplicateKeyException alreadyReserved) {
            RoadmapDuplicateRequest existing = mongo.findById(requestKey, RoadmapDuplicateRequest.class);
            if (existing != null && java.util.Objects.equals(existing.getRequestedName(), request.name().trim())
                    && java.util.Objects.equals(existing.getRequestedSource(), request.source().toUpperCase())
                    && Objects.equals(existing.getRequestedCheckpointId(), request.expectedCheckpointId())
                    && Objects.equals(existing.getRequestedCheckpointSequence(), request.expectedCheckpointSequence())) {
                if ("COMPLETED".equals(existing.getStatus()) && existing.getResponse() != null) return existing.getResponse();
            }
            throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        }
        RoadMap saved = null;
        List<String> fileIds = copiedNodes.stream().filter(node -> node.getResources() != null)
                .flatMap(node -> node.getResources().stream()).map(com.techmap.roadmap.entity.ResourceNode::getFileId)
                .filter(fileId -> fileId != null && !fileId.isBlank()).distinct().toList();
        if (limits.periodId() != null && !limits.periodId().isBlank()) {
            try {
                paymentRestClient.reserveRoadmapCreation(userId, limits.periodId(), quotaOperationId);
            } catch (RuntimeException failure) {
                mongo.remove(org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("_id").is(requestKey)),
                        RoadmapDuplicateRequest.class);
                throw failure;
            }
        }
        try {
            saved = roadmaps.save(duplicate);
            fileReferences.grant(sourceRoadmapId, saved.getId(), userId, fileIds);
            RoadmapDraft draft = RoadmapDraft.builder().id(saved.getId()).roadmapId(saved.getId())
                    .name(saved.getName()).description(saved.getDescription()).nodes(new ArrayList<>(copiedNodes))
                    .edges(new ArrayList<>(copiedEdges)).attachments(new ArrayList<>(copiedAttachments))
                    .checkpointSequence(0).updatedAt(Instant.now()).build();
            mongo.insert(draft);
            CreateRoadMapResponse response = CreateRoadMapResponse.builder().id(saved.getId()).name(saved.getName())
                    .description(saved.getDescription()).creationSource(saved.getCreationSource()).build();
            receipt.setDestinationRoadmapId(saved.getId());
            receipt.setResponse(response);
            receipt.setStatus("COMPLETED");
            receipt.setCompletedAt(Instant.now());
            mongo.save(receipt);
            if (limits.periodId() != null && !limits.periodId().isBlank()) {
                paymentRestClient.commitRoadmapCreation(userId, limits.periodId(), quotaOperationId);
            }
            return response;
        } catch (RuntimeException failure) {
            if (limits.periodId() != null && !limits.periodId().isBlank()) {
                try { paymentRestClient.releaseRoadmapCreation(userId, limits.periodId(), quotaOperationId); }
                catch (RuntimeException releaseFailure) { failure.addSuppressed(releaseFailure); }
            }
            // Revoke even when grant reported an error: the storage service may have
            // persisted some/all references before the response was lost.
            if (saved != null && saved.getId() != null) {
                try { fileReferences.revoke(saved.getId(), userId, fileIds); }
                catch (RuntimeException revokeFailure) { failure.addSuppressed(revokeFailure); }
            }
            if (saved != null && saved.getId() != null) {
                mongo.remove(org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("_id").is(saved.getId())), RoadmapDraft.class);
                roadmaps.deleteById(saved.getId());
            }
            mongo.remove(org.springframework.data.mongodb.core.query.Query.query(
                    org.springframework.data.mongodb.core.query.Criteria.where("_id").is(requestKey)),
                    RoadmapDuplicateRequest.class);
            throw failure;
        }
    }

    private static <T> List<T> safe(List<T> values) { return values == null ? List.of() : values; }
    private static String requestKey(String sourceRoadmapId, String userId, String requestId) {
        return UUID.nameUUIDFromBytes((sourceRoadmapId + ":" + userId + ":" + requestId)
                .getBytes(StandardCharsets.UTF_8)).toString();
    }
}
