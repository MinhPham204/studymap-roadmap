package com.techmap.roadmap.service.impl;

import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationDtos.AllocationActivity;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassLearningItemConfig;
import com.techmap.classes.ClassResourcePlacement;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.FlashcardStudySession;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.roadmap.dto.response.roadmap.NodeTrackingResponse;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.RoadmapPublishedVersion;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.mapper.RoadmapMapper;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.util.List;
import java.util.Objects;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reconciles learner-visible node completion from server-owned Published and activity evidence. */
@Service
@Transactional
public class NodeCompletionService {
    private final MongoTemplate mongo;
    private final RoadMapRepository roadmaps;
    private final RoadmapUserNodeStatusRepository progressRepo;
    private final RoadmapMapper mapper;
    private final ClassRoadmapAllocationService allocations;
    private final ResourceStudyService resourceStudy;

    public NodeCompletionService(MongoTemplate mongo, RoadMapRepository roadmaps,
            RoadmapUserNodeStatusRepository progressRepo, RoadmapMapper mapper,
            ClassRoadmapAllocationService allocations, ResourceStudyService resourceStudy) {
        this.mongo = mongo;
        this.roadmaps = roadmaps;
        this.progressRepo = progressRepo;
        this.mapper = mapper;
        this.allocations = allocations;
        this.resourceStudy = resourceStudy;
    }

    public NodeTrackingResponse reconcile(String roadmapId, String nodeId, String allocationId, String userId) {
        ClassRoadmapAllocation allocation = allocationId == null || allocationId.isBlank()
                ? null : allocations.requireLearnerAllocationForRoadmap(allocationId, roadmapId, userId);
        RoadmapPublishedCurrent published = mongo.findById(roadmapId, RoadmapPublishedCurrent.class);
        List<Node> publishedNodes;
        if (published != null) publishedNodes = published.getNodes();
        else {
            RoadmapPublishedVersion legacy = mongo.findOne(Query.query(Criteria.where("roadmapId").is(roadmapId))
                    .with(Sort.by(Sort.Direction.DESC, "versionNumber")), RoadmapPublishedVersion.class);
            publishedNodes = legacy == null ? null : legacy.getNodes();
        }
        if (publishedNodes == null) throw new AppException(ErrorCode.ROADMAP_VERSION_NOT_FOUND);
        Node node = publishedNodes.stream()
                .filter(item -> Objects.equals(nodeId, item.getNodeId())).findFirst().orElse(null);
        if (node == null) throw new AppException(ErrorCode.NODE_NOT_EXISTED);
        requireLearnerRoadmapAccess(roadmapId, allocation, userId);

        List<ClassLearningItemConfig> itemConfigs = allocation == null ? List.of() : mongo.find(Query.query(
                Criteria.where("allocationId").is(allocation.getId()).and("nodeId").is(nodeId)), ClassLearningItemConfig.class);
        boolean hasContentRequirement = node.getContent() != null && !node.getContent().isBlank()
                && required(itemConfigs, "CONTENT", null, true);
        boolean hasRequiredResource = node.getResources() != null && node.getResources().stream()
                .anyMatch(resource -> required(itemConfigs, "PUBLISHED_RESOURCE", resource.getResourceId(), Boolean.TRUE.equals(resource.getRequired())));
        List<AllocationActivity> requiredActivities = allocation == null ? List.of()
                : allocations.learningItems(allocation.getClassId(), allocation.getId(), userId).stream()
                        .filter(item -> Objects.equals(nodeId, item.nodeId()) && item.required()).toList();
        List<RoadmapActivityAttachment> personalActivities = allocation != null || published == null || published.getAttachments() == null
                ? List.of() : published.getAttachments().stream()
                .filter(item -> item.getScope() == RoadmapActivityAttachment.Scope.NODE && Objects.equals(nodeId, item.getNodeId()))
                .filter(this::isRequiredPersonalActivity).toList();
        List<ClassResourcePlacement> requiredClassResources = allocation == null ? List.of() : mongo.find(Query.query(
                Criteria.where("allocationId").is(allocationId).and("nodeId").is(nodeId).and("active").is(true)),
                ClassResourcePlacement.class).stream()
                .filter(placement -> placement.getResource() != null && required(itemConfigs, "CLASS_RESOURCE", placement.getId(),
                        Boolean.TRUE.equals(placement.getResource().getRequired())))
                .toList();
        boolean hasRequirements = hasContentRequirement || hasRequiredResource || !requiredActivities.isEmpty() || !personalActivities.isEmpty() || !requiredClassResources.isEmpty();
        boolean satisfied = hasRequirements;

        if (hasContentRequirement) {
            satisfied &= isResourceCompleted(roadmapId, nodeId, ResourceStudyService.NODE_CONTENT, allocationId, userId);
        }
        if (satisfied && node.getResources() != null) {
            for (ResourceNode resource : node.getResources()) {
                if (required(itemConfigs, "PUBLISHED_RESOURCE", resource.getResourceId(), Boolean.TRUE.equals(resource.getRequired())) && !isResourceCompleted(
                        roadmapId, nodeId, resource.getResourceId(), allocationId, userId)) {
                    satisfied = false;
                    break;
                }
            }
        }
        if (satisfied) {
            for (ClassResourcePlacement placement : requiredClassResources) {
                if (!isResourceCompleted(roadmapId, nodeId, placement.getId(), allocationId, userId)) {
                    satisfied = false;
                    break;
                }
            }
        }
        if (satisfied) {
            for (RoadmapActivityAttachment activity : personalActivities) {
                if (!isPersonalActivityCompleted(activity, roadmapId, userId)) { satisfied = false; break; }
            }
        }
        if (satisfied) {
            for (AllocationActivity activity : requiredActivities) {
                if (!isActivityCompleted(activity, allocation, roadmapId, userId)) {
                    satisfied = false;
                    break;
                }
            }
        }

        NodeProgressTracking progress = allocation == null
                ? progressRepo.findByUserIdAndRoadmapIdAndNodeIdAndAllocationIdIsNull(userId, roadmapId, nodeId)
                : progressRepo.findByUserIdAndRoadmapIdAndNodeIdAndAllocationIdAndRoadmapVersionId(
                        userId, roadmapId, nodeId, allocation.getId(), allocation.getRoadmapVersionId());
        if (progress == null) {
            progress = NodeProgressTracking.builder().roadmapId(roadmapId).nodeId(nodeId).userId(userId)
                    .allocationId(allocation == null ? null : allocation.getId())
                    .roadmapVersionId(allocation == null ? null : allocation.getRoadmapVersionId())
                    .trackingStatus(ENodeStatus.PENDING).build();
        }
        if (satisfied && (progress.getTrackingStatus() != ENodeStatus.DONE
                || !"LEARNING_EVIDENCE".equals(progress.getCompletionSource()))) {
            progress.setTrackingStatus(ENodeStatus.DONE);
            progress.setCompletionSource("LEARNING_EVIDENCE");
            progressRepo.save(progress);
        } else if (!satisfied && "LEARNING_EVIDENCE".equals(progress.getCompletionSource())) {
            progress.setTrackingStatus(ENodeStatus.IN_PROGRESS);
            progress.setCompletionSource(null);
            progressRepo.save(progress);
        }
        return mapper.toNodeTrackingResponse(progress);
    }

    private boolean required(List<ClassLearningItemConfig> configs, String type, String id, boolean defaultValue) {
        return configs.stream().filter(config -> Objects.equals(type, config.type()) && Objects.equals(id, config.itemId()))
                .map(ClassLearningItemConfig::required).filter(Objects::nonNull).findFirst().orElse(defaultValue);
    }

    private boolean isRequiredPersonalActivity(RoadmapActivityAttachment item) {
        if (item.getAssetType() == RoadmapActivityAttachment.AssetType.QUIZ) {
            Quiz quiz = mongo.findById(item.getAssetId(), Quiz.class);
            return quiz == null || Boolean.TRUE.equals(quiz.getKnowledgeCheckRequired());
        }
        if (item.getAssetType() == RoadmapActivityAttachment.AssetType.FLASHCARD) {
            FlashcardSet set = mongo.findById(item.getAssetId(), FlashcardSet.class);
            return set == null || Boolean.TRUE.equals(set.getKnowledgeCheckRequired());
        }
        return false;
    }

    private boolean isPersonalActivityCompleted(RoadmapActivityAttachment item, String roadmapId, String userId) {
        Criteria scope = new Criteria().andOperator(Criteria.where("allocationId").is(null),
                Criteria.where("roadmapId").is(roadmapId), Criteria.where("studentId").is(userId));
        return switch (item.getAssetType()) {
            case QUIZ -> mongo.exists(Query.query(new Criteria().andOperator(scope, Criteria.where("assetId").is(item.getAssetId()),
                    Criteria.where("submittedAt").ne(null), Criteria.where("gradingStatus").is("SUBMITTED"),
                    Criteria.where("creditConsumed").is(true), Criteria.where("isPassed").is(true), Criteria.where("deleted").ne(true))), QuizAttempt.class);
            case FLASHCARD -> mongo.exists(Query.query(new Criteria().andOperator(scope, Criteria.where("setId").is(item.getAssetId()),
                    Criteria.where("status").is(FlashcardStudySession.Status.COMPLETED), Criteria.where("completedAt").ne(null),
                    Criteria.where("deleted").ne(true))), FlashcardStudySession.class);
            case ASSIGNMENT -> false;
        };
    }

    private boolean isResourceCompleted(String roadmapId, String nodeId, String resourceId,
            String allocationId, String userId) {
        if (resourceId == null || resourceId.isBlank()) return false;
        try {
            ResourceStudyService.Evidence evidence = resourceStudy.get(roadmapId, nodeId, resourceId, allocationId, userId);
            return evidence != null && evidence.completedAt() != null;
        } catch (AppException missingOrUnavailable) {
            return false;
        }
    }

    private boolean isActivityCompleted(AllocationActivity activity, ClassRoadmapAllocation allocation,
            String roadmapId, String userId) {
        Criteria activityScope = new Criteria().andOperator(
                Criteria.where("allocationId").is(allocation.getId()),
                Criteria.where("roadmapId").is(roadmapId),
                Criteria.where("studentId").is(userId),
                Criteria.where("logicalActivityId").is(activity.logicalActivityId()));
        Criteria versionScopedActivity = new Criteria().andOperator(activityScope,
                Criteria.where("roadmapVersionId").is(allocation.getRoadmapVersionId()));
        return switch (activity.assetType()) {
            case QUIZ -> mongo.exists(Query.query(new Criteria().andOperator(activityScope,
                    Criteria.where("assetId").is(activity.assetId()), Criteria.where("submittedAt").ne(null),
                    Criteria.where("gradingStatus").is("SUBMITTED"), Criteria.where("creditConsumed").is(true),
                    Criteria.where("isPassed").is(true), Criteria.where("deleted").ne(true))), QuizAttempt.class);
            case ASSIGNMENT -> {
                AssignmentSubmission latest = mongo.findOne(Query.query(new Criteria().andOperator(versionScopedActivity,
                                Criteria.where("assignmentId").is(activity.assetId()), Criteria.where("isDeleted").ne(true)))
                        .with(Sort.by(Sort.Direction.DESC, "submissionRound").and(Sort.by(Sort.Direction.DESC, "submittedAt"))),
                        AssignmentSubmission.class);
                yield latest != null && latest.getSubmittedAt() != null;
            }
            case FLASHCARD -> mongo.exists(Query.query(new Criteria().andOperator(versionScopedActivity,
                    Criteria.where("setId").is(activity.assetId()), Criteria.where("status").is(FlashcardStudySession.Status.COMPLETED),
                    Criteria.where("completedAt").ne(null), Criteria.where("deleted").ne(true))), FlashcardStudySession.class);
        };
    }

    private void requireLearnerRoadmapAccess(String roadmapId, ClassRoadmapAllocation allocation, String userId) {
        if (allocation != null) return;
        RoadMap roadmap = roadmaps.findByIdAndIsDeletedFalse(roadmapId)
                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));
        boolean allowed = roadmap.getScope() == EAccessStatusRoadmap.PUBLIC
                || Objects.equals(roadmap.getOwnerId(), userId)
                || roadmap.getPermissions() != null && roadmap.getPermissions().stream()
                        .map(RoadMapAccessPermission::getUserId).anyMatch(userId::equals);
        if (!allowed) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
    }
}
