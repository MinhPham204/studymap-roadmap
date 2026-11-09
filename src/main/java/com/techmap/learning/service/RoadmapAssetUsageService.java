package com.techmap.learning.service;

import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.entity.Quiz;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.time.Instant;

@Service
@RequiredArgsConstructor
public class RoadmapAssetUsageService {
    private final MongoTemplate mongo;
    private final ClassRoadmapAllocationService allocations;

    public List<AssetUsage> list(RoadmapActivityAttachment.AssetType type, String assetId, String teacherId) {
        assertOwnedAsset(type, assetId, teacherId);
        List<AssetUsage> usages = new ArrayList<>();
        Query attachmentQuery = Query.query(Criteria.where("attachments").elemMatch(Criteria.where("assetType").is(type)
                .and("assetId").is(assetId)));
        for (RoadmapDraft draft : mongo.find(attachmentQuery, RoadmapDraft.class)) {
            if (!contains(draft.getAttachments(), type, assetId)) continue;
            RoadMap roadmap = mongo.findById(draft.getRoadmapId(), RoadMap.class);
            if (roadmap != null && Objects.equals(teacherId, roadmap.getOwnerId())) {
                addDraftUsages(usages, roadmap, draft.getAttachments(), type, assetId);
            }
        }
        for (RoadmapPublishedCurrent published : mongo.find(attachmentQuery, RoadmapPublishedCurrent.class)) {
            if (!contains(published.getAttachments(), type, assetId)) continue;
            RoadMap roadmap = mongo.findById(published.getRoadmapId(), RoadMap.class);
            if (roadmap == null || !Objects.equals(teacherId, roadmap.getOwnerId())) continue;
            List<ClassRoadmapAllocation> roadmapAllocations = mongo.find(
                    Query.query(Criteria.where("roadmapId").is(published.getRoadmapId())), ClassRoadmapAllocation.class);
            for (var attachment : published.getAttachments()) {
                if (!matches(attachment, type, assetId)) continue;
                usages.add(new AssetUsage("PUBLISHED", published.getRoadmapId(), published.getName(), attachment.getLogicalActivityId(),
                        attachment.getLogicalActivityId(), attachment.getScope().name(), attachment.getNodeId(), null, null,
                        null, null, published.getPublishEventId(), null));
                for (ClassRoadmapAllocation allocation : roadmapAllocations) {
                    ClassActivityPlacement override = mongo.findOne(Query.query(Criteria.where("allocationId").is(allocation.getId())
                            .and("logicalActivityId").is(attachment.getLogicalActivityId())
                            .and("overridesSharedActivity").is(true).and("active").is(true)), ClassActivityPlacement.class);
                    String state = override == null ? "ALLOCATION_SHARED" : "ALLOCATION_OVERRIDDEN";
                    usages.add(new AssetUsage(state, published.getRoadmapId(), published.getName(),
                            override == null ? attachment.getLogicalActivityId() : override.getId(), attachment.getLogicalActivityId(),
                            attachment.getScope().name(), attachment.getNodeId(), allocation.getId(), allocation.getClassId(),
                            null, null, published.getPublishEventId(), override == null ? null
                                    : override.getUpdatedAt() == null ? override.getCreatedAt() : override.getUpdatedAt()));
                }
            }
        }
        for (ClassActivityPlacement placement : mongo.find(Query.query(Criteria.where("assetType").is(type)
                .and("assetId").is(assetId).and("active").is(true)), ClassActivityPlacement.class)) {
            try {
                ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(placement.getAllocationId(), teacherId);
                if (!Objects.equals(allocation.getRoadmapId(), placement.getRoadmapId())) continue;
                RoadMap roadmap = mongo.findById(placement.getRoadmapId(), RoadMap.class);
                usages.add(new AssetUsage("CLASS_PLACEMENT", placement.getRoadmapId(), roadmap == null ? null : roadmap.getName(), placement.getId(),
                        placement.getLogicalActivityId(), placement.getScope().name(), placement.getNodeId(), placement.getAllocationId(), allocation.getClassId(),
                        null, null, null, placement.getUpdatedAt() == null ? placement.getCreatedAt() : placement.getUpdatedAt()));
            } catch (AppException inaccessibleAllocation) {
                // Do not reveal another teacher's class placement.
            }
        }
        if (type == RoadmapActivityAttachment.AssetType.QUIZ) {
            Quiz quiz = mongo.findById(assetId, Quiz.class);
            if (quiz != null && Objects.equals(teacherId, quiz.getTeacherId())
                    && (org.springframework.util.StringUtils.hasText(quiz.getRoadmapId())
                    || org.springframework.util.StringUtils.hasText(quiz.getNodeId()))) {
                RoadMap roadmap = org.springframework.util.StringUtils.hasText(quiz.getRoadmapId())
                        ? mongo.findById(quiz.getRoadmapId(), RoadMap.class) : null;
                usages.add(new AssetUsage("LEGACY_DIRECT", quiz.getRoadmapId(), roadmap == null ? null : roadmap.getName(),
                        quiz.getId(), quiz.getId(), org.springframework.util.StringUtils.hasText(quiz.getNodeId()) ? "NODE" : "ROADMAP",
                        quiz.getNodeId(), null, null, null, null, null, null));
            }
        }
        return List.copyOf(usages);
    }

    private void addDraftUsages(List<AssetUsage> usages, RoadMap roadmap, List<RoadmapActivityAttachment> attachments,
                                RoadmapActivityAttachment.AssetType type, String assetId) {
        if (attachments == null) return;
        for (var attachment : attachments) if (matches(attachment, type, assetId)) {
            RoadmapDraft draft = mongo.findById(roadmap.getId(), RoadmapDraft.class);
            usages.add(new AssetUsage("DRAFT", roadmap.getId(), roadmap.getName(), attachment.getLogicalActivityId(), attachment.getLogicalActivityId(),
                    attachment.getScope().name(), attachment.getNodeId(), null, null,
                    draft == null ? null : draft.getCheckpointId(), draft == null ? null : draft.getCheckpointSequence(), null, null));
        }
    }

    private boolean contains(List<RoadmapActivityAttachment> attachments, RoadmapActivityAttachment.AssetType type, String assetId) {
        return attachments != null && attachments.stream().anyMatch(item -> matches(item, type, assetId));
    }

    private boolean matches(RoadmapActivityAttachment attachment, RoadmapActivityAttachment.AssetType type, String assetId) {
        return attachment != null && attachment.getAssetType() == type && Objects.equals(assetId, attachment.getAssetId());
    }

    private void assertOwnedAsset(RoadmapActivityAttachment.AssetType type, String assetId, String teacherId) {
        boolean owned = switch (type) {
            case QUIZ -> { Quiz item = mongo.findById(assetId, Quiz.class); yield item != null && Objects.equals(teacherId, item.getTeacherId()); }
            case ASSIGNMENT -> { Assignment item = mongo.findById(assetId, Assignment.class); yield item != null && Objects.equals(teacherId, item.getTeacherId()); }
            case FLASHCARD -> { FlashcardSet item = mongo.findById(assetId, FlashcardSet.class); yield item != null && Objects.equals(teacherId, item.getTeacherId()); }
        };
        if (!owned) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
    }

    public record AssetUsage(String state, String roadmapId, String roadmapName, String usageId, String logicalActivityId,
                             String scope, String nodeId, String allocationId, String classId,
                             String checkpointId, Long checkpointSequence, String publishEventId, Instant placementUpdatedAt) { }
}
