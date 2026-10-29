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
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ECreationSource;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RoadmapDuplicationService {
    private final RoadMapRepository roadmaps;
    private final MongoTemplate mongo;
    private final RoadmapDraftService drafts;
    private final RoadmapVersionService published;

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

        List<Node> sourceNodes;
        List<Edge> sourceEdges;
        List<RoadmapActivityAttachment> sourceAttachments;
        String description;
        if ("DRAFT".equalsIgnoreCase(request.source())) {
            RoadmapDraft draft = drafts.requireDraft(sourceRoadmapId);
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
                        .map(resource -> new com.techmap.roadmap.entity.ResourceNode(resource.getTitle(), resource.getUrl()))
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

        RoadMap duplicate = RoadMap.builder().ownerId(userId).name(request.name().trim())
                .description(description == null ? "" : description)
                .scope(EAccessStatusRoadmap.GROUP).creationSource(ECreationSource.MANUAL)
                .imageUrl(source.getImageUrl()).category(source.getCategory())
                .nodes(new ArrayList<>(copiedNodes)).edges(new ArrayList<>(copiedEdges))
                .resources(new ArrayList<>()).permissions(new ArrayList<>()).build();
        RoadMap saved = roadmaps.save(duplicate);
        RoadmapDraft draft = RoadmapDraft.builder().id(saved.getId()).roadmapId(saved.getId())
                .name(saved.getName()).description(saved.getDescription()).nodes(new ArrayList<>(copiedNodes))
                .edges(new ArrayList<>(copiedEdges)).attachments(new ArrayList<>(copiedAttachments))
                .checkpointSequence(0).updatedAt(Instant.now()).build();
        try {
            mongo.insert(draft);
        } catch (RuntimeException failure) {
            roadmaps.deleteById(saved.getId());
            throw failure;
        }
        return CreateRoadMapResponse.builder().id(saved.getId()).name(saved.getName())
                .description(saved.getDescription()).creationSource(saved.getCreationSource()).build();
    }

    private static <T> List<T> safe(List<T> values) { return values == null ? List.of() : values; }
}
