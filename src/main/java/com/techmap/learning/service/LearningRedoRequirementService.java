package com.techmap.learning.service;

import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.dto.request.RequestRedoRequest;
import com.techmap.learning.dto.response.RedoRequirementResponse;
import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.LearningRedoRequirement;
import com.techmap.learning.entity.Quiz;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LearningRedoRequirementService {
    private final MongoTemplate mongo;
    private final ClassRoadmapAllocationService allocations;

    public List<RedoRequirementResponse> request(String classId, String allocationId,
            RequestRedoRequest request, String actorId) {
        ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(allocationId, actorId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        if (request.assetType() != RoadmapActivityAttachment.AssetType.QUIZ
                && request.assetType() != RoadmapActivityAttachment.AssetType.ASSIGNMENT) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        String ownerId = request.assetType() == RoadmapActivityAttachment.AssetType.QUIZ
                ? ownerOfQuiz(request.assetId()) : ownerOfAssignment(request.assetId());
        if (!Objects.equals(ownerId, actorId)) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        if (!isCurrentActivity(allocation, request)) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        Instant now = Instant.now();
        return request.studentIds().stream().distinct().map(studentId -> {
            // Membership is checked against the allocation, and an explicit student must be enrolled.
            allocations.requireLearnerAllocation(allocationId, studentId);
            Query existingQuery = Query.query(Criteria.where("allocationId").is(allocationId)
                    .and("logicalActivityId").is(request.logicalActivityId())
                    .and("changeEventId").is(request.changeEventId()).and("studentId").is(studentId));
            LearningRedoRequirement existing = mongo.findOne(existingQuery, LearningRedoRequirement.class);
            if (existing != null) return RedoRequirementResponse.from(existing);
            LearningRedoRequirement requirement = LearningRedoRequirement.builder().id(UUID.randomUUID().toString())
                    .allocationId(allocationId).roadmapId(allocation.getRoadmapId())
                    .logicalActivityId(request.logicalActivityId()).changeEventId(request.changeEventId())
                    .studentId(studentId).assetId(request.assetId()).assetType(request.assetType())
                    .requestedBy(actorId).reason(request.reason().trim()).createdAt(now)
                    .status(LearningRedoRequirement.Status.PENDING).build();
            try { return RedoRequirementResponse.from(mongo.insert(requirement)); }
            catch (DuplicateKeyException race) {
                LearningRedoRequirement saved = mongo.findOne(existingQuery, LearningRedoRequirement.class);
                if (saved == null) throw race;
                return RedoRequirementResponse.from(saved);
            }
        }).toList();
    }

    public List<RedoRequirementResponse> listForTeacher(String classId, String allocationId, String actorId) {
        ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(allocationId, actorId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return mongo.find(Query.query(Criteria.where("allocationId").is(allocationId)
                .and("roadmapId").is(allocation.getRoadmapId())), LearningRedoRequirement.class)
                .stream().map(RedoRequirementResponse::from).toList();
    }

    public List<RedoRequirementResponse> listForStudent(String classId, String allocationId, String studentId) {
        ClassRoadmapAllocation allocation = allocations.requireLearnerAllocation(allocationId, studentId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return mongo.find(Query.query(Criteria.where("allocationId").is(allocationId)
                .and("studentId").is(studentId)), LearningRedoRequirement.class)
                .stream().map(RedoRequirementResponse::from).toList();
    }

    public LearningRedoRequirement pending(String allocationId, String activityId, String assetId, String studentId) {
        if (allocationId == null || activityId == null) return null;
        return mongo.findOne(Query.query(Criteria.where("allocationId").is(allocationId)
                .and("logicalActivityId").is(activityId).and("assetId").is(assetId)
                .and("studentId").is(studentId).and("status").is(LearningRedoRequirement.Status.PENDING)),
                LearningRedoRequirement.class);
    }

    public void complete(String requirementId, String resultId) {
        if (requirementId == null) return;
        mongo.updateFirst(Query.query(Criteria.where("_id").is(requirementId)
                        .and("status").is(LearningRedoRequirement.Status.PENDING)),
                org.springframework.data.mongodb.core.query.Update.update("status", LearningRedoRequirement.Status.COMPLETED)
                        .set("completedResultId", resultId).set("completedAt", Instant.now()),
                LearningRedoRequirement.class);
    }

    private boolean isCurrentActivity(ClassRoadmapAllocation allocation, RequestRedoRequest request) {
        RoadmapPublishedCurrent current = mongo.findById(allocation.getRoadmapId(), RoadmapPublishedCurrent.class);
        boolean shared = current != null && Objects.equals(current.getPublishEventId(), request.changeEventId())
                && current.getAttachments() != null && current.getAttachments().stream().anyMatch(a ->
                Objects.equals(a.getLogicalActivityId(), request.logicalActivityId())
                        && Objects.equals(a.getAssetId(), request.assetId()) && a.getAssetType() == request.assetType())
                && current.getLastPublishChanges() != null && current.getLastPublishChanges().stream().anyMatch(change ->
                Objects.equals(change.getLogicalId(), request.logicalActivityId())
                        && "ACTIVITY_UPDATED".equals(change.getType()));
        boolean placement = mongo.findOne(Query.query(Criteria.where("allocationId").is(allocation.getId())
                .and("logicalActivityId").is(request.logicalActivityId()).and("assetId").is(request.assetId())
                .and("active").is(true).and("events.requestId").is(request.changeEventId())),
                ClassActivityPlacement.class) != null;
        return shared || placement;
    }

    private String ownerOfQuiz(String id) {
        Quiz value = mongo.findById(id, Quiz.class);
        return value == null ? null : value.getTeacherId();
    }
    private String ownerOfAssignment(String id) {
        Assignment value = mongo.findById(id, Assignment.class);
        return value == null ? null : value.getTeacherId();
    }
}
