package com.techmap.roadmap.service.impl;

import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.grpc.client.IStorageGrpcClient;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.util.List;
import java.util.Objects;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

/** Teacher configuration and server-side resolution of explicit video requirements. */
@Service
@RequiredArgsConstructor
public class VideoQuizGateService {
    private final MongoTemplate mongo;
    private final IStorageGrpcClient storage;
    private final ClassRoadmapAllocationService allocations;

    public record RequiredVideo(String nodeId, String resourceId, String title, long durationMillis) { }
    public static class UnusableConfiguredVideo extends RuntimeException {
        private final String resourceId;
        public UnusableConfiguredVideo(String resourceId) { super("Configured video is missing or untrackable"); this.resourceId = resourceId; }
        public String getResourceId() { return resourceId; }
    }

    public List<String> configureDraft(String roadmapId, String logicalId, List<String> ids) {
        RoadmapDraft draft = mongo.findById(roadmapId, RoadmapDraft.class);
        if (draft == null) throw invalid();
        RoadmapActivityAttachment attachment = find(draft.getAttachments(), logicalId);
        validateForConfiguration(draft.getNodes(), attachment.getScope(), attachment.getNodeId(), ids);
        var result = mongo.updateFirst(Query.query(Criteria.where("_id").is(roadmapId)
                        .and("attachments.logicalActivityId").is(logicalId)),
                new Update().set("attachments.$.requiredVideoResourceIds", List.copyOf(ids)), RoadmapDraft.class);
        if (result.getMatchedCount() == 0) throw invalid();
        return List.copyOf(ids);
    }

    public List<String> configurePublished(String roadmapId, String logicalId, List<String> ids) {
        RoadmapPublishedCurrent current = mongo.findById(roadmapId, RoadmapPublishedCurrent.class);
        if (current == null) throw invalid();
        RoadmapActivityAttachment attachment = find(current.getAttachments(), logicalId);
        validateForConfiguration(current.getNodes(), attachment.getScope(), attachment.getNodeId(), ids);
        var result = mongo.updateFirst(Query.query(Criteria.where("_id").is(roadmapId)
                        .and("publishEventId").is(current.getPublishEventId())
                        .and("attachments.logicalActivityId").is(logicalId)),
                new Update().set("attachments.$.requiredVideoResourceIds", List.copyOf(ids)), RoadmapPublishedCurrent.class);
        if (result.getMatchedCount() == 0) throw invalid();
        return List.copyOf(ids);
    }

    public List<String> configurePlacement(String classId, String allocationId, String placementId,
                                           List<String> ids, String teacherId) {
        var allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
        if (!Objects.equals(classId, allocation.getClassId())) throw invalid();
        ClassActivityPlacement placement = mongo.findOne(Query.query(Criteria.where("_id").is(placementId)
                .and("allocationId").is(allocationId).and("active").is(true)), ClassActivityPlacement.class);
        if (placement == null || placement.getAssetType() != RoadmapActivityAttachment.AssetType.QUIZ) throw invalid();
        RoadmapPublishedCurrent current = mongo.findById(allocation.getRoadmapId(), RoadmapPublishedCurrent.class);
        if (current == null) throw invalid();
        validateForConfiguration(current.getNodes(), placement.getScope(), placement.getNodeId(), ids);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(placementId).and("active").is(true)),
                new Update().set("requiredVideoResourceIds", List.copyOf(ids)), ClassActivityPlacement.class);
        return List.copyOf(ids);
    }

    public List<RequiredVideo> requirements(String roadmapId, String quizId, String allocationId) {
        return requirements(roadmapId, quizId, allocationId, null);
    }

    public List<RequiredVideo> requirements(String roadmapId, String quizId, String allocationId, String logicalActivityId) {
        RoadmapPublishedCurrent current = mongo.findById(roadmapId, RoadmapPublishedCurrent.class);
        if (current == null) {
            ClassActivityPlacement gatedPlacement = mongo.findOne(Query.query(Criteria.where("roadmapId").is(roadmapId)
                    .and("assetId").is(quizId).and("assetType").is(RoadmapActivityAttachment.AssetType.QUIZ)
                    .and("active").is(true).and("requiredVideoResourceIds.0").exists(true)), ClassActivityPlacement.class);
            if (gatedPlacement != null) throw invalid();
            return List.of();
        }
        List<String> ids = null;
        RoadmapActivityAttachment.Scope scope = null;
        String nodeId = null;
        boolean placementFound = false;
        if (allocationId != null && !allocationId.isBlank()) {
            Criteria placementCriteria = Criteria.where("allocationId").is(allocationId)
                    .and("assetId").is(quizId).and("assetType").is(RoadmapActivityAttachment.AssetType.QUIZ)
                    .and("active").is(true);
            if (logicalActivityId != null) placementCriteria.and("logicalActivityId").is(logicalActivityId);
            ClassActivityPlacement placement = mongo.findOne(Query.query(placementCriteria), ClassActivityPlacement.class);
            if (placement != null) {
                placementFound = true;
                ids = placement.getRequiredVideoResourceIds();
                scope = placement.getScope(); nodeId = placement.getNodeId();
            }
        }
        if (!placementFound) {
            RoadmapActivityAttachment attachment = current.getAttachments() == null ? null : current.getAttachments().stream()
                    .filter(a -> a.getAssetType() == RoadmapActivityAttachment.AssetType.QUIZ
                            && Objects.equals(a.getAssetId(), quizId) && (logicalActivityId == null || Objects.equals(logicalActivityId, a.getLogicalActivityId()))).findFirst().orElse(null);
            if (attachment == null) {
                if (allocationId == null || allocationId.isBlank()) {
                    ClassActivityPlacement classOnly = mongo.findOne(Query.query(Criteria.where("assetId").is(quizId)
                            .and("assetType").is(RoadmapActivityAttachment.AssetType.QUIZ)
                            .and("active").is(true)), ClassActivityPlacement.class);
                    if (classOnly != null) throw invalid();
                }
                return List.of();
            }
            ids = attachment.getRequiredVideoResourceIds();
            scope = attachment.getScope(); nodeId = attachment.getNodeId();
        }
        if (ids == null || ids.isEmpty()) return List.of();
        return validate(current.getNodes(), scope, nodeId, ids);
    }

    private List<RequiredVideo> validate(List<Node> nodes, RoadmapActivityAttachment.Scope scope,
                                         String nodeId, List<String> ids) {
        if (ids == null || ids.size() > 20 || ids.stream().anyMatch(id -> id == null || id.isBlank())
                || ids.stream().distinct().count() != ids.size()) throw invalid();
        return ids.stream().map(id -> {
            List<RequiredVideo> matches = nodes == null ? List.of() : nodes.stream()
                    .filter(node -> scope == RoadmapActivityAttachment.Scope.ROADMAP || Objects.equals(nodeId, node.getNodeId()))
                    .flatMap(node -> node.getResources() == null ? java.util.stream.Stream.<RequiredVideo>empty()
                            : node.getResources().stream().filter(r -> Objects.equals(id, r.getResourceId()))
                                .map(r -> video(node, r)))
                    .toList();
            if (matches.size() != 1) throw new UnusableConfiguredVideo(id);
            return matches.get(0);
        }).toList();
    }

    private RequiredVideo video(Node node, ResourceNode resource) {
        if (!"VIDEO".equals(resource.getKind()) || resource.getFileId() == null)
            throw new UnusableConfiguredVideo(resource.getResourceId());
        IStorageGrpcClient.VideoMetadata metadata = storage.getVideoMetadata(resource.getFileId());
        if (metadata == null || metadata.durationMillis() <= 0)
            throw new UnusableConfiguredVideo(resource.getResourceId());
        return new RequiredVideo(node.getNodeId(), resource.getResourceId(), resource.getTitle(), metadata.durationMillis());
    }

    private RoadmapActivityAttachment find(List<RoadmapActivityAttachment> attachments, String logicalId) {
        RoadmapActivityAttachment value = attachments == null ? null : attachments.stream()
                .filter(a -> Objects.equals(logicalId, a.getLogicalActivityId())).findFirst().orElse(null);
        if (value == null || value.getAssetType() != RoadmapActivityAttachment.AssetType.QUIZ) throw invalid();
        return value;
    }

    private void validateForConfiguration(List<Node> nodes, RoadmapActivityAttachment.Scope scope,
                                          String nodeId, List<String> ids) {
        try { validate(nodes, scope, nodeId, ids); }
        catch (UnusableConfiguredVideo badVideo) { throw invalid(); }
    }

    private AppException invalid() { return new AppException(ErrorCode.RESOURCE_STUDY_KIND_INVALID); }
}
