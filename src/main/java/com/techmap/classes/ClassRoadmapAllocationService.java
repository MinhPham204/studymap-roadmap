package com.techmap.classes;

import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.entity.FlashcardStudySession;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.entity.ResourceStudyState;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.techmap.classes.ClassRoadmapAllocationDtos.*;

@Service
@RequiredArgsConstructor
public class ClassRoadmapAllocationService {
    private final MongoTemplate mongo;
    private final RoadMapRepository roadmaps;
    private final RoadmapVersionService versions;

    public List<com.techmap.roadmap.dto.response.roadmap.RoadmapResponse> listSharedRoadmaps(String userId, String search) {
        return listSharedRoadmaps(userId, search, null);
    }

    public record LearnerAllocation(ClassRoadmapAllocation allocation, String className) {}

    public List<LearnerAllocation> listLearnerAllocations(String userId) {
        var classes = mongo.find(Query.query(Criteria.where("students.userId").is(userId)), Classroom.class);
        var classrooms = new java.util.LinkedHashMap<String, Classroom>();
        for (var classroom : classes) {
            if (classroom.getStudents() != null && classroom.getStudents().stream()
                    .anyMatch(student -> Objects.equals(student.userId(), userId))) classrooms.put(classroom.getId(), classroom);
        }
        if (classrooms.isEmpty()) return List.of();
        return mongo.find(Query.query(Criteria.where("classId").in(classrooms.keySet()))
                .with(org.springframework.data.domain.Sort.by("id")), ClassRoadmapAllocation.class).stream()
                .filter(item -> ClassAllocationAudience.includes(mongo, item, classrooms.get(item.getClassId()), userId))
                .map(item -> new LearnerAllocation(item, classrooms.get(item.getClassId()).getName())).toList();
    }

    /** List each currently authorized class allocation without granting permanent roadmap permissions. */
    public List<com.techmap.roadmap.dto.response.roadmap.RoadmapResponse> listSharedRoadmaps(String userId,
            String search, String categoryId) {
        var assignments = listLearnerAllocations(userId);
        if (assignments.isEmpty()) return List.of();
        var ids = assignments.stream().map(item -> item.allocation().getRoadmapId()).distinct().toList();
        var sources = new java.util.HashMap<String, RoadMap>();
        for (var source : mongo.find(Query.query(Criteria.where("_id").in(ids).and("is_deleted").is(false)), RoadMap.class)) {
            sources.put(source.getId(), source);
        }
        var published = new java.util.HashMap<String, com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse>();
        for (String id : sources.keySet()) {
            try { published.put(id, versions.getCurrent(id)); }
            catch (AppException missing) {
                if (missing.getErrorCode() != ErrorCode.ROADMAP_VERSION_NOT_FOUND) throw missing;
            }
        }
        var pattern = search == null || search.isBlank() ? null
                : java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(search.trim()),
                    java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
        var groupIds = assignments.stream().map(entry -> entry.allocation().getGroupId()).filter(Objects::nonNull).distinct().toList();
        var groupNames = new java.util.HashMap<String, String>();
        if (!groupIds.isEmpty()) {
            for (var group : mongo.find(Query.query(Criteria.where("_id").in(groupIds)), ClassGroup.class)) {
                groupNames.put(group.getId(), group.getName());
            }
        }
        var responses = new java.util.ArrayList<com.techmap.roadmap.dto.response.roadmap.RoadmapResponse>();
        for (var entry : assignments) {
            var assignment = entry.allocation();
            var source = sources.get(assignment.getRoadmapId());
            if (source == null) continue;
            var content = published.get(assignment.getRoadmapId());
            String name = content == null ? "Assigned roadmap" : content.name();
            if (pattern != null && !pattern.matcher(Objects.toString(name, "")).find()) continue;
            if (categoryId != null && !categoryId.isBlank()
                    && (content == null || content.category() == null || !categoryId.trim().equals(content.category().getId()))) continue;
            var nodes = content == null || content.nodes() == null ? List.<com.techmap.roadmap.entity.Node>of() : content.nodes();
            var done = mongo.find(Query.query(Criteria.where("userId").is(userId).and("roadmapId").is(assignment.getRoadmapId())
                    .and("allocationId").is(assignment.getId()).and("roadmapVersionId").is(assignment.getRoadmapVersionId())
                    .and("trackingStatus").is(com.techmap.roadmap.enums.ENodeStatus.DONE)), com.techmap.roadmap.entity.NodeProgressTracking.class);
            var progress = content == null ? null : com.techmap.roadmap.service.impl.RoadmapCatalogEnricher.toProgress(nodes,
                    done.stream().map(com.techmap.roadmap.entity.NodeProgressTracking::getNodeId).toList());
            var context = com.techmap.roadmap.dto.response.roadmap.RoadmapSourceResponse.builder()
                    .kind(com.techmap.roadmap.dto.response.roadmap.RoadmapSourceResponse.Kind.CLASS)
                    .classId(assignment.getClassId()).className(entry.className())
                    .groupId(assignment.getGroupId()).groupName(groupNames.get(assignment.getGroupId()))
                    .allocationId(assignment.getId()).publishedAvailable(content != null).progress(progress)
                    .startAt(assignment.getStartAt()).deadlineAt(assignment.getDeadlineAt()).build();
            responses.add(com.techmap.roadmap.dto.response.roadmap.RoadmapResponse.builder()
                    .id(assignment.getRoadmapId()).name(name).description(content == null
                            ? "Published content is unavailable. Ask your teacher to publish this roadmap." : content.description())
                    .nodes(List.of()).edges(List.of())
                    .ownerId(source.getOwnerId()).imageUrl(source.getImageUrl()).scope(source.getScope())
                    .category(content == null ? null : content.category()).permission(ERoadMapPermission.VIEW)
                    .classId(assignment.getClassId()).className(entry.className())
                    .allocationId(assignment.getId()).hasPublished(content != null).publishedAvailable(content != null)
                    .updatedAt(content == null ? assignment.getUpdatedAt() : content.publishedAt())
                    .preview(com.techmap.roadmap.service.impl.RoadmapCatalogEnricher.toPreview(nodes, content == null ? List.of() : content.edges()))
                    .progress(progress).sources(List.of(context)).build());
        }
        return responses;
    }

    public List<AllocationResponse> list(String classId, String userId) {
        Classroom classroom = requireClassAccess(classId, userId);
        return mongo.find(Query.query(Criteria.where("classId").is(classId)), ClassRoadmapAllocation.class)
                .stream().filter(allocation -> Objects.equals(classroom.getOwnerId(), userId)
                        || ClassAllocationAudience.includes(mongo, allocation, classroom, userId)).map(this::response).toList();
    }

    public AllocationResponse create(String classId, String roadmapId, String userId) {
        return create(classId, new CreateRequest(roadmapId), userId);
    }

    public AllocationResponse create(String classId, CreateRequest request, String userId) {
        requireOwner(classId, userId);
        String roadmapId = request.roadmapId();
        RoadMap roadmap = requireOwnedRoadmap(roadmapId, userId);
        if (request.groupId() != null) {
            ClassGroup group = mongo.findById(request.groupId(), ClassGroup.class);
            if (group == null || !Objects.equals(classId, group.getClassId()))
                throw new AppException(ErrorCode.CLASS_GROUP_NOT_FOUND);
        }
        // New allocations follow the roadmap identity and always resolve its current Published content.
        var published = versions.getCurrent(roadmapId);
        var requirements = validateRequirements(request.requirements(), published, List.of());
        Instant now = Instant.now();
        ClassRoadmapAllocation allocation = ClassRoadmapAllocation.builder()
                .id(UUID.randomUUID().toString()).classId(classId).roadmapId(roadmap.getId())
                .groupId(request.groupId()).requirements(requirements)
                .roadmapVersionId(null).versionHistory(List.of())
                .events(List.of(changeEvent("ALLOCATION_CREATED")))
                .assignedBy(userId).createdAt(now).updatedAt(now).build();
        return response(mongo.insert(allocation));
    }

    public PublishedAllocationResponse getPublished(String classId, String allocationId, String userId) {
        Classroom classroom = requireClassAccess(classId, userId);
        ClassRoadmapAllocation allocation = requireAllocation(classId, allocationId);
        if (!Objects.equals(classroom.getOwnerId(), userId) && !ClassAllocationAudience.includes(mongo, allocation, classroom, userId))
            throw new AppException(ErrorCode.FORBIDDEN);
        if (!Objects.equals(classroom.getOwnerId(), userId)) requireStarted(allocation);
        return new PublishedAllocationResponse(response(allocation), versions.getCurrent(allocation.getRoadmapId()));
    }

    public ClassRoadmapAllocation requireHistoricalLearnerVersion(String allocationId, String roadmapId,
                                                                   String versionId, String userId) {
        ClassRoadmapAllocation allocation = requireLearnerAllocationForRoadmap(allocationId, roadmapId, userId);
        boolean versionBelongsToAllocation = Objects.equals(allocation.getRoadmapVersionId(), versionId)
                || allocation.getVersionHistory() != null && allocation.getVersionHistory().stream()
                .anyMatch(entry -> Objects.equals(entry.getRoadmapVersionId(), versionId));
        if (!versionBelongsToAllocation) {
            versionBelongsToAllocation = hasEvidence(allocationId, versionId, userId);
        }
        if (!versionBelongsToAllocation) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return allocation;
    }

    public ClassRoadmapAllocation requireLearnerAllocation(String allocationId, String userId) {
        ClassRoadmapAllocation allocation = mongo.findById(allocationId, ClassRoadmapAllocation.class);
        if (allocation == null) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        Classroom classroom = mongo.findById(allocation.getClassId(), Classroom.class);
        if (!ClassAllocationAudience.includes(mongo, allocation, classroom, userId)) {
            throw new AppException(ErrorCode.FORBIDDEN);
        }
        requireStarted(allocation);
        return allocation;
    }

    public ClassRoadmapAllocation requireTeacherAllocation(String allocationId, String userId) {
        ClassRoadmapAllocation allocation = mongo.findById(allocationId, ClassRoadmapAllocation.class);
        if (allocation == null) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        requireOwner(allocation.getClassId(), userId);
        return allocation;
    }

    public ClassRoadmapAllocation requireLearnerAllocationForRoadmap(String allocationId, String roadmapId, String userId) {
        ClassRoadmapAllocation allocation = requireLearnerAllocation(allocationId, userId);
        if (!Objects.equals(roadmapId, allocation.getRoadmapId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return allocation;
    }

    public void requireLearnerMembership(String allocationId, String userId) {
        requireLearnerAllocation(allocationId, userId);
    }

    public record ActivityAccess(ClassRoadmapAllocation allocation, String logicalActivityId, String placementId, String nodeId) {}

    public ActivityAccess requireLearnerActivity(String allocationId,
            com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType type, String assetId, String userId) {
        return requireLearnerActivity(allocationId, null, type, assetId, userId);
    }

    public ActivityAccess requireLearnerActivity(String allocationId, String logicalActivityId,
            com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType type, String assetId, String userId) {
        ClassRoadmapAllocation allocation = requireLearnerAllocation(allocationId, userId);
        var matching = learningInventory(allocation).stream().filter(item -> item.assetType() == type
                && Objects.equals(item.assetId(), assetId) && (logicalActivityId == null || Objects.equals(item.logicalActivityId(), logicalActivityId))).toList();
        if (matching.size() != 1) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        var item = matching.getFirst();
        return new ActivityAccess(allocation, item.logicalActivityId(), item.placementId(), item.nodeId());
    }

    public List<AllocationActivity> learningItems(String classId, String allocationId, String userId) {
        Classroom classroom = requireClassAccess(classId, userId);
        ClassRoadmapAllocation allocation = requireAllocation(classId, allocationId);
        if (!Objects.equals(classroom.getOwnerId(), userId)) requireLearnerAllocation(allocationId, userId);
        return learningInventory(allocation);
    }

    /** Read-only, allocation-scoped progress snapshot for the current learner and effective Published items. */
    public LearningProgressResponse learningProgress(String classId, String allocationId, String userId) {
        return learningProgress(classId, allocationId, userId, userId, false);
    }

    /** Teacher-only, read-only progress for an eligible learner in this allocation. */
    public LearningProgressResponse teacherLearningProgress(String classId, String allocationId,
            String studentId, String teacherId) {
        return learningProgress(classId, allocationId, studentId, teacherId, true);
    }

    private LearningProgressResponse learningProgress(String classId, String allocationId,
            String userId, String actorId, boolean teacherRead) {
        Classroom classroom = requireClassAccess(classId, actorId);
        ClassRoadmapAllocation allocation = requireAllocation(classId, allocationId);
        if (teacherRead) {
            if (!Objects.equals(classroom.getOwnerId(), actorId)
                    || !ClassAllocationAudience.includes(mongo, allocation, classroom, userId))
                throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        } else {
            if (Objects.equals(classroom.getOwnerId(), actorId)) throw new AppException(ErrorCode.FORBIDDEN);
            requireLearnerAllocation(allocationId, actorId);
        }

        var published = versions.getCurrent(allocation.getRoadmapId());
        List<Node> nodes = published.nodes() == null ? List.of() : published.nodes();
        List<Node> learningNodes = nodes.stream()
                .filter(node -> node.getNodeType() == com.techmap.roadmap.enums.ENodeType.TOPIC_NODE)
                .filter(node -> node.getNodeId() != null).toList();
        List<String> nodeIds = learningNodes.stream().map(Node::getNodeId).toList();
        var nodeProgress = mongo.find(Query.query(Criteria.where("userId").is(userId)
                .and("roadmapId").is(allocation.getRoadmapId()).and("allocationId").is(allocationId)
                .and("roadmapVersionId").is(allocation.getRoadmapVersionId())), NodeProgressTracking.class);
        var nodeStatus = new java.util.HashMap<String, String>();
        var nodeCompletionSource = new java.util.HashMap<String, String>();
        nodeProgress.forEach(item -> nodeStatus.put(item.getNodeId(), item.getTrackingStatus() == null
                ? "PENDING" : item.getTrackingStatus().name()));
        nodeProgress.forEach(item -> nodeCompletionSource.put(item.getNodeId(), item.getCompletionSource()));

        var effectiveItems = new java.util.LinkedHashMap<ProgressKey, String>();
        var currentRevisions = new java.util.HashMap<ProgressKey, String>();
        var itemRequirements = new java.util.HashMap<ProgressKey, Boolean>();
        var requiredByNode = new java.util.HashMap<String, java.util.Set<ProgressKey>>();
        var itemConfigs = mongo.find(Query.query(Criteria.where("allocationId").is(allocationId)), ClassLearningItemConfig.class);
        for (Node node : learningNodes) {
            if (node.getContent() != null && !node.getContent().isBlank()) {
                var key = new ProgressKey("CONTENT", node.getNodeId(), "__node_content__", null);
                effectiveItems.put(key, "TO_LEARN");
                itemRequirements.put(key, itemConfigRequired(itemConfigs, key, true));
                currentRevisions.put(key, com.techmap.roadmap.service.impl.ResourceStudyService.contentRevisionFor(
                        "__node_content__", "CONTENT", node.getContent()));
                if (itemConfigRequired(itemConfigs, key, true)) requiredByNode.computeIfAbsent(node.getNodeId(), ignored -> new java.util.HashSet<>()).add(key);
            }
            if (node.getResources() != null) for (ResourceNode resource : node.getResources()) {
                if (resource.getResourceId() != null) {
                    var key = new ProgressKey("PUBLISHED_RESOURCE", node.getNodeId(), resource.getResourceId(), null);
                    effectiveItems.put(key, "TO_LEARN");
                    itemRequirements.put(key, itemConfigRequired(itemConfigs, key, Boolean.TRUE.equals(resource.getRequired())));
                    currentRevisions.put(key, resourceRevision(resource));
                    if (itemConfigRequired(itemConfigs, key, Boolean.TRUE.equals(resource.getRequired())))
                        requiredByNode.computeIfAbsent(node.getNodeId(), ignored -> new java.util.HashSet<>()).add(key);
                }
            }
        }
        var classResources = mongo.find(Query.query(Criteria.where("allocationId").is(allocationId)
                .and("active").is(true)), ClassResourcePlacement.class);
        for (ClassResourcePlacement placement : classResources) {
            if (placement.getResource() != null && placement.getNodeId() != null && nodeIds.contains(placement.getNodeId())) {
                var key = new ProgressKey("CLASS_RESOURCE", placement.getNodeId(), placement.getId(), null);
                effectiveItems.put(key, "TO_LEARN");
                itemRequirements.put(key, itemConfigRequired(itemConfigs, key, Boolean.TRUE.equals(placement.getResource().getRequired())));
                currentRevisions.put(key, resourceRevision(placement.getResource(), placement.getId()));
                if (itemConfigRequired(itemConfigs, key, Boolean.TRUE.equals(placement.getResource().getRequired())))
                    requiredByNode.computeIfAbsent(placement.getNodeId(), ignored -> new java.util.HashSet<>()).add(key);
            }
        }
        List<AllocationActivity> activities = learningInventory(allocation);
        for (AllocationActivity activity : activities) {
            var key = new ProgressKey(activity.assetType().name(), activity.nodeId(), activity.assetId(), activity.logicalActivityId());
            effectiveItems.put(key, "TO_LEARN");
            itemRequirements.put(key, activity.required());
            if (activity.required() && activity.nodeId() != null)
                requiredByNode.computeIfAbsent(activity.nodeId(), ignored -> new java.util.HashSet<>()).add(key);
        }

        var progressByKey = new java.util.HashMap<ProgressKey, String>();
        if (!nodeIds.isEmpty()) {
            List<ResourceStudyState> states = mongo.find(Query.query(Criteria.where("userId").is(userId)
                    .and("allocationId").is(allocationId).and("roadmapId").is(allocation.getRoadmapId())
                    .and("nodeId").in(nodeIds)), ResourceStudyState.class);
            for (ResourceStudyState state : states) {
                for (String type : List.of("CONTENT", "PUBLISHED_RESOURCE", "CLASS_RESOURCE")) {
                    String itemId = "CONTENT".equals(type) && "__node_content__".equals(state.getResourceId())
                            ? "__node_content__" : state.getResourceId();
                    ProgressKey key = new ProgressKey(type, state.getNodeId(), itemId, null);
                    if (!effectiveItems.containsKey(key)) continue;
                    if (!Objects.equals(currentRevisions.get(key), state.getContentRevision())) continue;
                    progressByKey.put(key, state.getCompletedAt() != null ? "DONE"
                            : state.getOpenedAt() != null ? "IN_PROGRESS" : "TO_LEARN");
                }
            }
        }

        if (!activities.isEmpty()) {
            List<String> logicalIds = activities.stream().map(AllocationActivity::logicalActivityId).distinct().toList();
            Criteria quizScope = new Criteria().andOperator(Criteria.where("allocationId").is(allocationId),
                    Criteria.where("roadmapId").is(allocation.getRoadmapId()),
                    Criteria.where("studentId").is(userId), Criteria.where("logicalActivityId").in(logicalIds));
            Criteria versionScopedActivity = new Criteria().andOperator(quizScope,
                    Criteria.where("roadmapVersionId").is(allocation.getRoadmapVersionId()));
            for (QuizAttempt attempt : mongo.find(Query.query(new Criteria().andOperator(quizScope,
                    Criteria.where("deleted").ne(true))), QuizAttempt.class)) {
                String status = attempt.getSubmittedAt() != null && "SUBMITTED".equals(attempt.getGradingStatus())
                        && Boolean.TRUE.equals(attempt.getCreditConsumed()) && Boolean.TRUE.equals(attempt.getIsPassed())
                        ? "DONE" : "IN_PROGRESS";
                putProgress(progressByKey, effectiveItems, new ProgressKey("QUIZ", activityNode(activities, attempt.getLogicalActivityId()),
                        attempt.getAssetId(), attempt.getLogicalActivityId()), status);
            }
            List<AssignmentSubmission> submissions = mongo.find(Query.query(new Criteria().andOperator(versionScopedActivity,
                    Criteria.where("isDeleted").ne(true))), AssignmentSubmission.class);
            var latestSubmissions = new java.util.HashMap<String, AssignmentSubmission>();
            for (AssignmentSubmission submission : submissions) {
                String key = submission.getLogicalActivityId() + "|" + submission.getAssignmentId();
                AssignmentSubmission previous = latestSubmissions.get(key);
                if (previous == null || isLaterSubmission(submission, previous)) latestSubmissions.put(key, submission);
            }
            for (AssignmentSubmission submission : latestSubmissions.values()) {
                String status = submission.getSubmittedAt() != null ? "DONE" : "IN_PROGRESS";
                putProgress(progressByKey, effectiveItems, new ProgressKey("ASSIGNMENT", activityNode(activities, submission.getLogicalActivityId()),
                        submission.getAssignmentId(), submission.getLogicalActivityId()), status);
            }
            for (FlashcardStudySession session : mongo.find(Query.query(new Criteria().andOperator(versionScopedActivity,
                    Criteria.where("deleted").ne(true))), FlashcardStudySession.class)) {
                String status = session.getCompletedAt() != null && session.getStatus() == FlashcardStudySession.Status.COMPLETED
                        ? "DONE" : "IN_PROGRESS";
                putProgress(progressByKey, effectiveItems, new ProgressKey("FLASHCARD", activityNode(activities, session.getLogicalActivityId()),
                        session.getSetId(), session.getLogicalActivityId()), status);
            }
        }

        List<ItemProgressItem> itemItems = effectiveItems.entrySet().stream().map(entry -> {
            ProgressKey key = entry.getKey();
            return new ItemProgressItem(key.type(), key.nodeId(), key.itemId(), key.logicalActivityId(),
                    progressByKey.getOrDefault(key, entry.getValue()), itemRequirements.get(key));
        }).toList();
        List<NodeProgressItem> nodeItems = learningNodes.stream().map(node -> {
            String status = nodeStatus.getOrDefault(node.getNodeId(), "PENDING");
            var required = requiredByNode.getOrDefault(node.getNodeId(), java.util.Set.of());
            if ("DONE".equals(status) && "LEARNING_EVIDENCE".equals(nodeCompletionSource.get(node.getNodeId()))
                    && required.stream().anyMatch(key -> !"DONE".equals(progressByKey.get(key)))) {
                status = "IN_PROGRESS";
            }
            return new NodeProgressItem(node.getNodeId(), status);
        }).toList();
        return new LearningProgressResponse(allocation.getRoadmapId(), allocationId,
                allocation.getRoadmapVersionId(), nodeItems, itemItems);
    }

    /** Personal-scope batch progress for the shared learner outline. */
    public LearningProgressResponse personalLearningProgress(String roadmapId, String userId) {
        RoadMap roadmap = roadmaps.findByIdAndIsDeletedFalse(roadmapId)
                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));
        boolean allowed = roadmap.getScope() == EAccessStatusRoadmap.PUBLIC || Objects.equals(roadmap.getOwnerId(), userId)
                || roadmap.getPermissions() != null && roadmap.getPermissions().stream()
                        .anyMatch(permission -> Objects.equals(permission.getUserId(), userId));
        if (!allowed) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);

        var published = versions.getCurrent(roadmapId);
        List<Node> nodes = published.nodes() == null ? List.of() : published.nodes();
        List<String> nodeIds = nodes.stream().map(Node::getNodeId).filter(Objects::nonNull).toList();
        ActivityAssets activityAssets = loadActivityAssets(published.attachments(), List.of());
        var storedNodes = mongo.find(Query.query(Criteria.where("userId").is(userId).and("roadmapId").is(roadmapId)
                .and("allocationId").is(null)), NodeProgressTracking.class);
        var nodeStatus = new java.util.HashMap<String, String>();
        var nodeCompletionSource = new java.util.HashMap<String, String>();
        storedNodes.forEach(item -> nodeStatus.put(item.getNodeId(), item.getTrackingStatus() == null
                ? "PENDING" : item.getTrackingStatus().name()));
        storedNodes.forEach(item -> nodeCompletionSource.put(item.getNodeId(), item.getCompletionSource()));

        var effectiveItems = new java.util.LinkedHashMap<ProgressKey, String>();
        var currentRevisions = new java.util.HashMap<ProgressKey, String>();
        var itemRequirements = new java.util.HashMap<ProgressKey, Boolean>();
        var requiredByNode = new java.util.HashMap<String, java.util.Set<ProgressKey>>();
        for (Node node : nodes) {
            if (node.getContent() != null && !node.getContent().isBlank()) {
                var key = new ProgressKey("CONTENT", node.getNodeId(), "__node_content__", null);
                effectiveItems.put(key, "TO_LEARN");
                itemRequirements.put(key, true);
                currentRevisions.put(key, com.techmap.roadmap.service.impl.ResourceStudyService.contentRevisionFor(
                        "__node_content__", "CONTENT", node.getContent()));
                requiredByNode.computeIfAbsent(node.getNodeId(), ignored -> new java.util.HashSet<>()).add(key);
            }
            if (node.getResources() != null) for (ResourceNode resource : node.getResources()) {
                if (resource.getResourceId() == null) continue;
                var key = new ProgressKey("PUBLISHED_RESOURCE", node.getNodeId(), resource.getResourceId(), null);
                effectiveItems.put(key, "TO_LEARN");
                itemRequirements.put(key, Boolean.TRUE.equals(resource.getRequired()));
                currentRevisions.put(key, resourceRevision(resource));
                if (Boolean.TRUE.equals(resource.getRequired()))
                    requiredByNode.computeIfAbsent(node.getNodeId(), ignored -> new java.util.HashSet<>()).add(key);
            }
        }
        var activities = new java.util.ArrayList<AllocationActivity>();
        if (published.attachments() != null) for (var attachment : published.attachments()) {
            if (!isUsableActivityAsset(activityAssets, attachment.getAssetType(), attachment.getAssetId())) continue;
            String title = activityTitle(activityAssets, attachment.getAssetType(), attachment.getAssetId());
            boolean required = activityRequired(activityAssets, attachment.getAssetType(), attachment.getAssetId());
            var item = new AllocationActivity(attachment.getLogicalActivityId(), null, attachment.getNodeId(),
                    attachment.getAssetType(), attachment.getAssetId(), title, required, null, null);
            activities.add(item);
            var key = new ProgressKey(item.assetType().name(), item.nodeId(), item.assetId(), item.logicalActivityId());
            effectiveItems.put(key, "TO_LEARN");
            itemRequirements.put(key, required);
            if (required && item.nodeId() != null)
                requiredByNode.computeIfAbsent(item.nodeId(), ignored -> new java.util.HashSet<>()).add(key);
        }

        var progressByKey = new java.util.HashMap<ProgressKey, String>();
        if (!nodeIds.isEmpty()) {
            List<ResourceStudyState> states = mongo.find(Query.query(Criteria.where("userId").is(userId)
                    .and("allocationId").is(null).and("roadmapId").is(roadmapId).and("nodeId").in(nodeIds)), ResourceStudyState.class);
            for (ResourceStudyState state : states) {
                String type = "__node_content__".equals(state.getResourceId()) ? "CONTENT" : "PUBLISHED_RESOURCE";
                var key = new ProgressKey(type, state.getNodeId(), state.getResourceId(), null);
                if (!effectiveItems.containsKey(key) || !Objects.equals(currentRevisions.get(key), state.getContentRevision())) continue;
                progressByKey.put(key, state.getCompletedAt() != null ? "DONE" : state.getOpenedAt() != null ? "IN_PROGRESS" : "TO_LEARN");
            }
        }
        if (!activities.isEmpty()) {
            List<String> logicalIds = activities.stream().map(AllocationActivity::logicalActivityId).filter(Objects::nonNull).distinct().toList();
            Criteria common = new Criteria().andOperator(Criteria.where("allocationId").is(null),
                    Criteria.where("roadmapId").is(roadmapId), Criteria.where("studentId").is(userId),
                    Criteria.where("logicalActivityId").in(logicalIds));
            for (QuizAttempt attempt : mongo.find(Query.query(new Criteria().andOperator(common,
                    Criteria.where("deleted").ne(true))), QuizAttempt.class)) {
                String status = attempt.getSubmittedAt() != null && "SUBMITTED".equals(attempt.getGradingStatus())
                        && Boolean.TRUE.equals(attempt.getCreditConsumed()) && Boolean.TRUE.equals(attempt.getIsPassed())
                        ? "DONE" : "IN_PROGRESS";
                putProgress(progressByKey, effectiveItems, new ProgressKey("QUIZ", activityNode(activities, attempt.getLogicalActivityId()),
                        attempt.getAssetId(), attempt.getLogicalActivityId()), status);
            }
            List<AssignmentSubmission> submissions = mongo.find(Query.query(new Criteria().andOperator(common,
                    Criteria.where("isDeleted").ne(true))), AssignmentSubmission.class);
            var latestSubmissions = new java.util.HashMap<String, AssignmentSubmission>();
            for (AssignmentSubmission submission : submissions) {
                String key = submission.getLogicalActivityId() + "|" + submission.getAssignmentId();
                AssignmentSubmission previous = latestSubmissions.get(key);
                if (previous == null || isLaterSubmission(submission, previous)) latestSubmissions.put(key, submission);
            }
            for (AssignmentSubmission submission : latestSubmissions.values()) {
                putProgress(progressByKey, effectiveItems, new ProgressKey("ASSIGNMENT", activityNode(activities, submission.getLogicalActivityId()),
                        submission.getAssignmentId(), submission.getLogicalActivityId()), submission.getSubmittedAt() != null ? "DONE" : "IN_PROGRESS");
            }
            for (FlashcardStudySession session : mongo.find(Query.query(new Criteria().andOperator(common,
                    Criteria.where("deleted").ne(true))), FlashcardStudySession.class)) {
                String status = session.getCompletedAt() != null && session.getStatus() == FlashcardStudySession.Status.COMPLETED
                        ? "DONE" : "IN_PROGRESS";
                putProgress(progressByKey, effectiveItems, new ProgressKey("FLASHCARD", activityNode(activities, session.getLogicalActivityId()),
                        session.getSetId(), session.getLogicalActivityId()), status);
            }
        }

        var itemItems = effectiveItems.entrySet().stream().map(entry -> new ItemProgressItem(entry.getKey().type(),
                entry.getKey().nodeId(), entry.getKey().itemId(), entry.getKey().logicalActivityId(),
                progressByKey.getOrDefault(entry.getKey(), entry.getValue()), itemRequirements.get(entry.getKey()))).toList();
        var nodeItems = nodes.stream().map(node -> {
            String status = nodeStatus.getOrDefault(node.getNodeId(), "PENDING");
            var required = requiredByNode.getOrDefault(node.getNodeId(), java.util.Set.of());
            if ("DONE".equals(status) && "LEARNING_EVIDENCE".equals(nodeCompletionSource.get(node.getNodeId()))
                    && required.stream().anyMatch(key -> !"DONE".equals(progressByKey.get(key))))
                status = "IN_PROGRESS";
            return new NodeProgressItem(node.getNodeId(), status);
        }).toList();
        return new LearningProgressResponse(roadmapId, null, null, nodeItems, itemItems);
    }

    public LearningProgressResponse learningProgressForRoadmap(String roadmapId, String allocationId, String userId) {
        if (allocationId == null || allocationId.isBlank()) return personalLearningProgress(roadmapId, userId);
        ClassRoadmapAllocation allocation = mongo.findById(allocationId, ClassRoadmapAllocation.class);
        if (allocation == null || !Objects.equals(roadmapId, allocation.getRoadmapId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return learningProgress(allocation.getClassId(), allocationId, userId);
    }

    private boolean itemConfigRequired(List<ClassLearningItemConfig> configs, ProgressKey key, boolean defaultValue) {
        String configType = key.type();
        String itemId = "CONTENT".equals(configType) ? null : key.itemId();
        return configs.stream().filter(config -> Objects.equals(config.type(), configType)
                        && Objects.equals(config.nodeId(), key.nodeId()) && Objects.equals(config.itemId(), itemId))
                .map(ClassLearningItemConfig::required).filter(Objects::nonNull).findFirst().orElse(defaultValue);
    }

    String resourceRevision(ResourceNode resource) {
        return resourceRevision(resource, resource.getResourceId());
    }

    String resourceRevision(ResourceNode resource, String resourceId) {
        String identity = resource.getFileId() != null ? resource.getFileId() : resource.getUrl();
        return com.techmap.roadmap.service.impl.ResourceStudyService.contentRevisionFor(
                resourceId, resource.getKind(), identity);
    }

    private String activityNode(List<AllocationActivity> activities, String logicalActivityId) {
        return activities.stream().filter(item -> Objects.equals(item.logicalActivityId(), logicalActivityId))
                .map(AllocationActivity::nodeId).findFirst().orElse(null);
    }

    private boolean isLaterSubmission(AssignmentSubmission candidate, AssignmentSubmission previous) {
        int candidateRound = candidate.getSubmissionRound() == null ? 0 : candidate.getSubmissionRound();
        int previousRound = previous.getSubmissionRound() == null ? 0 : previous.getSubmissionRound();
        if (candidateRound != previousRound) return candidateRound > previousRound;
        java.util.Date candidateAt = candidate.getSubmittedAt();
        java.util.Date previousAt = previous.getSubmittedAt();
        if (candidateAt == null) return false;
        return previousAt == null || candidateAt.after(previousAt);
    }

    private void putProgress(java.util.Map<ProgressKey, String> target, java.util.Map<ProgressKey, String> effectiveItems,
                             ProgressKey key, String status) {
        if (!effectiveItems.containsKey(key)) return;
        if ("DONE".equals(status) || !"DONE".equals(target.get(key))) target.put(key, status);
    }
    private record ProgressKey(String type, String nodeId, String itemId, String logicalActivityId) {}
    private record ActivityAssets(java.util.Map<String, com.techmap.learning.entity.Quiz> quizzes,
            java.util.Map<String, com.techmap.learning.entity.Assignment> assignments,
            java.util.Map<String, com.techmap.learning.entity.FlashcardSet> flashcards) {}

    List<AllocationActivity> learningInventory(ClassRoadmapAllocation allocation) {
        String allocationId = allocation.getId();
        var published = versions.getCurrent(allocation.getRoadmapId());
        var placements = mongo.find(Query.query(Criteria.where("allocationId").is(allocationId).and("active").is(true)), ClassActivityPlacement.class);
        ActivityAssets assets = loadActivityAssets(published.attachments(), placements);
        var effective = placements.stream().filter(item -> published.placementResolutions() == null
                || published.placementResolutions().stream().noneMatch(resolution -> Objects.equals(resolution.getAllocationId(), allocationId)
                    && Objects.equals(resolution.getPlacementId(), item.getId()) && "HIDE".equals(resolution.getAction())))
                .filter(item -> isUsableActivityAsset(assets, item.getAssetType(), item.getAssetId())).toList();
        java.util.Map<String, AllocationActivity> items = new java.util.LinkedHashMap<>();
        if (published.attachments() != null) for (var item : published.attachments()) {
            if (isUsableActivityAsset(assets, item.getAssetType(), item.getAssetId()))
                putLearningItem(items, allocation, item.getLogicalActivityId(), null, item.getNodeId(), item.getAssetType(), item.getAssetId(), assets);
        }
        for (var item : effective) {
            String nodeId = item.getNodeId();
            if (published.placementResolutions() != null) for (var resolution : published.placementResolutions()) {
                if (Objects.equals(resolution.getAllocationId(), allocationId) && Objects.equals(resolution.getPlacementId(), item.getId())
                        && "MOVE_TO_NODE".equals(resolution.getAction())) nodeId = resolution.getTargetNodeId();
            }
            putLearningItem(items, allocation, item.getLogicalActivityId(), item.getId(), nodeId, item.getAssetType(), item.getAssetId(), assets);
        }
        return List.copyOf(items.values());
    }

    private ActivityAssets loadActivityAssets(
            List<com.techmap.roadmap.entity.RoadmapActivityAttachment> attachments,
            List<ClassActivityPlacement> placements) {
        var quizIds = new java.util.HashSet<String>();
        var assignmentIds = new java.util.HashSet<String>();
        var flashcardIds = new java.util.HashSet<String>();
        if (attachments != null) for (var item : attachments) addActivityAssetId(
                item.getAssetType(), item.getAssetId(), quizIds, assignmentIds, flashcardIds);
        if (placements != null) for (var item : placements) addActivityAssetId(
                item.getAssetType(), item.getAssetId(), quizIds, assignmentIds, flashcardIds);

        var quizzes = quizIds.isEmpty() ? List.<com.techmap.learning.entity.Quiz>of()
                : mongo.find(Query.query(Criteria.where("_id").in(quizIds)), com.techmap.learning.entity.Quiz.class);
        var assignments = assignmentIds.isEmpty() ? List.<com.techmap.learning.entity.Assignment>of()
                : mongo.find(Query.query(Criteria.where("_id").in(assignmentIds)), com.techmap.learning.entity.Assignment.class);
        var flashcards = flashcardIds.isEmpty() ? List.<com.techmap.learning.entity.FlashcardSet>of()
                : mongo.find(Query.query(Criteria.where("_id").in(flashcardIds)), com.techmap.learning.entity.FlashcardSet.class);
        return new ActivityAssets(quizzes.stream().collect(java.util.stream.Collectors.toMap(
                        com.techmap.learning.entity.Quiz::getId, item -> item)),
                assignments.stream().collect(java.util.stream.Collectors.toMap(
                        com.techmap.learning.entity.Assignment::getId, item -> item)),
                flashcards.stream().collect(java.util.stream.Collectors.toMap(
                        com.techmap.learning.entity.FlashcardSet::getId, item -> item)));
    }

    private void addActivityAssetId(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType type, String assetId,
            java.util.Set<String> quizzes, java.util.Set<String> assignments, java.util.Set<String> flashcards) {
        if (assetId == null || type == null) return;
        switch (type) {
            case QUIZ -> quizzes.add(assetId);
            case ASSIGNMENT -> assignments.add(assetId);
            case FLASHCARD -> flashcards.add(assetId);
        }
    }

    private boolean isUsableActivityAsset(ActivityAssets assets,
            com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType type, String assetId) {
        if (assetId == null || type == null) return false;
        return switch (type) {
            case QUIZ -> { var item = assets.quizzes().get(assetId); yield item != null && !Boolean.TRUE.equals(item.getDeleted()); }
            case ASSIGNMENT -> { var item = assets.assignments().get(assetId); yield item != null && !Boolean.TRUE.equals(item.getIsDeleted()); }
            case FLASHCARD -> { var item = assets.flashcards().get(assetId); yield item != null && !Boolean.TRUE.equals(item.getDeleted()); }
        };
    }

    private String activityTitle(ActivityAssets assets,
            com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType type, String assetId) {
        return switch (type) {
            case QUIZ -> java.util.Optional.ofNullable(assets.quizzes().get(assetId)).map(com.techmap.learning.entity.Quiz::getTitle).orElse("Quiz");
            case ASSIGNMENT -> java.util.Optional.ofNullable(assets.assignments().get(assetId)).map(com.techmap.learning.entity.Assignment::getTitle).orElse("Assignment");
            case FLASHCARD -> java.util.Optional.ofNullable(assets.flashcards().get(assetId)).map(com.techmap.learning.entity.FlashcardSet::getTitle).orElse("Flashcard");
        };
    }

    private boolean activityRequired(ActivityAssets assets,
            com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType type, String assetId) {
        return switch (type) {
            case QUIZ -> { var item = assets.quizzes().get(assetId); yield item == null || Boolean.TRUE.equals(item.getKnowledgeCheckRequired()); }
            case ASSIGNMENT -> false;
            case FLASHCARD -> { var item = assets.flashcards().get(assetId); yield item == null || Boolean.TRUE.equals(item.getKnowledgeCheckRequired()); }
        };
    }

    private void putLearningItem(java.util.Map<String, AllocationActivity> items, ClassRoadmapAllocation allocation,
            String logicalId, String placementId, String nodeId, com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType type,
            String assetId, ActivityAssets assets) {
        if (logicalId == null || logicalId.isBlank()) return;
        String title = activityTitle(assets, type, assetId);
        boolean required = allocation.getRequirements() != null && allocation.getRequirements().stream().anyMatch(item ->
                Objects.equals(logicalId, item.logicalActivityId()) && item.assetType() == type && Objects.equals(assetId, item.assetId()) && item.required());
        var schedule = effectiveSchedule(allocation, nodeId, logicalId);
        items.put(logicalId, new AllocationActivity(logicalId, placementId, nodeId, type, assetId, title, required, schedule.startAt(), schedule.deadlineAt()));
    }

    private ClassRoadmapAllocation requireAllocation(String classId, String allocationId) {
        ClassRoadmapAllocation value = mongo.findOne(Query.query(Criteria.where("_id").is(allocationId)
                .and("classId").is(classId)), ClassRoadmapAllocation.class);
        if (value == null) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return value;
    }

    private boolean hasEvidence(String allocationId, String versionId, String userId) {
        Query query = Query.query(Criteria.where("allocationId").is(allocationId)
                .and("studentId").is(userId).and("roadmapVersionId").is(versionId));
        return mongo.exists(query, QuizAttempt.class) || mongo.exists(query, AssignmentSubmission.class);
    }

    private boolean hasAnyEvidence(String allocationId, String versionId) {
        Query query = Query.query(Criteria.where("allocationId").is(allocationId).and("roadmapVersionId").is(versionId));
        return mongo.exists(query, QuizAttempt.class) || mongo.exists(query, AssignmentSubmission.class);
    }

    private Classroom requireClassAccess(String classId, String userId) {
        Classroom classroom = mongo.findById(classId, Classroom.class);
        if (classroom == null) throw new AppException(ErrorCode.CLASS_NOT_FOUND);
        if (!Objects.equals(classroom.getOwnerId(), userId) && classroom.getStudents().stream()
                .noneMatch(student -> Objects.equals(student.userId(), userId))) throw new AppException(ErrorCode.FORBIDDEN);
        return classroom;
    }

    private void requireOwner(String classId, String userId) {
        Classroom classroom = requireClassAccess(classId, userId);
        if (!Objects.equals(classroom.getOwnerId(), userId)) throw new AppException(ErrorCode.FORBIDDEN);
    }

    /** Only the roadmap owner may assign it; shared EDIT permission stays limited to the Draft. */
    private RoadMap requireOwnedRoadmap(String roadmapId, String userId) {
        RoadMap roadmap = roadmaps.findByIdAndIsDeletedFalse(roadmapId)
                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));
        if (!Objects.equals(roadmap.getOwnerId(), userId)) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return roadmap;
    }

    private AllocationResponse response(ClassRoadmapAllocation value) {
        return new AllocationResponse(value.getId(), value.getClassId(), value.getRoadmapId(),
                value.getRoadmapVersionId(), value.getAssignedBy(), value.getCreatedAt(), value.getUpdatedAt(), value.getGroupId(),
                value.getRequirements() == null ? List.of() : value.getRequirements(), value.getStartAt(), value.getDeadlineAt(),
                value.getNodeDeadlines() == null ? java.util.Map.of() : value.getNodeDeadlines(),
                value.getActivityDeadlines() == null ? java.util.Map.of() : value.getActivityDeadlines());
    }

    public AllocationResponse setSchedule(String classId, String allocationId, ScheduleRequest schedule, String userId) {
        ClassRoadmapAllocation allocation = requireTeacherAllocation(allocationId, userId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        if (schedule == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var deadlines = schedule.nodeDeadlines() == null ? java.util.Map.<String, Instant>of() : schedule.nodeDeadlines();
        if (deadlines.size() > 1000 || schedule.startAt() != null && schedule.deadlineAt() != null
                && schedule.deadlineAt().isBefore(schedule.startAt())) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var published = versions.getCurrent(allocation.getRoadmapId());
        for (var entry : deadlines.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null
                    || published.nodes() == null || published.nodes().stream().noneMatch(node -> Objects.equals(node.getNodeId(), entry.getKey())))
                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
            if (schedule.startAt() != null && entry.getValue().isBefore(schedule.startAt())) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        var activityDeadlines = schedule.activityDeadlines() == null
                ? allocation.getActivityDeadlines() == null ? java.util.Map.<String, Instant>of() : allocation.getActivityDeadlines() : schedule.activityDeadlines();
        if (activityDeadlines.size() > 1000) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        java.util.Set<String> activityIds = new java.util.HashSet<>();
        if (published.attachments() != null) published.attachments().forEach(item -> activityIds.add(item.getLogicalActivityId()));
        mongo.find(Query.query(Criteria.where("allocationId").is(allocationId).and("active").is(true)), ClassActivityPlacement.class)
                .forEach(item -> activityIds.add(item.getLogicalActivityId()));
        for (var entry : activityDeadlines.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null || !activityIds.contains(entry.getKey())
                    || schedule.startAt() != null && entry.getValue().isBefore(schedule.startAt()))
                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        if (Objects.equals(schedule.startAt(), allocation.getStartAt()) && Objects.equals(schedule.deadlineAt(), allocation.getDeadlineAt())
                && Objects.equals(deadlines, allocation.getNodeDeadlines() == null ? java.util.Map.of() : allocation.getNodeDeadlines())
                && Objects.equals(activityDeadlines, allocation.getActivityDeadlines() == null ? java.util.Map.of() : allocation.getActivityDeadlines())) return response(allocation);
        var scheduleEvent = changeEvent("SCHEDULE_UPDATED");
        scheduleEvent.setScheduleSnapshot(true);
        scheduleEvent.setDeadlineChanged(!Objects.equals(schedule.deadlineAt(), allocation.getDeadlineAt())
                || !Objects.equals(deadlines, allocation.getNodeDeadlines() == null ? java.util.Map.of() : allocation.getNodeDeadlines())
                || !Objects.equals(activityDeadlines, allocation.getActivityDeadlines() == null ? java.util.Map.of() : allocation.getActivityDeadlines()));
        scheduleEvent.setStartAt(schedule.startAt());
        scheduleEvent.setDeadlineAt(schedule.deadlineAt());
        scheduleEvent.setNodeDeadlines(java.util.Map.copyOf(deadlines));
        scheduleEvent.setActivityDeadlines(java.util.Map.copyOf(activityDeadlines));
        var saved = mongo.findAndModify(Query.query(Criteria.where("_id").is(allocationId).and("classId").is(classId).and("updatedAt").is(allocation.getUpdatedAt())),
                new org.springframework.data.mongodb.core.query.Update().set("startAt", schedule.startAt())
                        .set("deadlineAt", schedule.deadlineAt()).set("nodeDeadlines", java.util.Map.copyOf(deadlines))
                        .set("activityDeadlines", java.util.Map.copyOf(activityDeadlines)).set("updatedAt", Instant.now())
                        .push("events", scheduleEvent),
                org.springframework.data.mongodb.core.FindAndModifyOptions.options().returnNew(true), ClassRoadmapAllocation.class);
        if (saved == null) throw new AppException(ErrorCode.CLASS_ALLOCATION_CONFLICT);
        return response(saved);
    }

    public EffectiveSchedule effectiveSchedule(ClassRoadmapAllocation allocation, String nodeId) {
        return effectiveSchedule(allocation, nodeId, null);
    }

    public EffectiveSchedule effectiveSchedule(ClassRoadmapAllocation allocation, String nodeId, String logicalActivityId) {
        Instant activityDeadline = logicalActivityId == null || allocation.getActivityDeadlines() == null ? null : allocation.getActivityDeadlines().get(logicalActivityId);
        return effectiveItemSchedule(allocation, nodeId, activityDeadline);
    }

    /** Resolve an already validated item override without copying inherited deadlines into child items. */
    public EffectiveSchedule effectiveItemSchedule(ClassRoadmapAllocation allocation, String nodeId, Instant itemDeadline) {
        Instant nodeDeadline = nodeId == null || allocation.getNodeDeadlines() == null ? null : allocation.getNodeDeadlines().get(nodeId);
        if (itemDeadline != null) return new EffectiveSchedule(allocation.getStartAt(), itemDeadline);
        return new EffectiveSchedule(allocation.getStartAt(), nodeDeadline == null ? allocation.getDeadlineAt() : nodeDeadline);
    }

    private void requireStarted(ClassRoadmapAllocation allocation) {
        if (allocation.getStartAt() != null && Instant.now().isBefore(allocation.getStartAt()))
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
    }

    public AllocationResponse setRequirements(String classId, String allocationId,
            List<ActivityRequirement> requirements, String userId) {
        ClassRoadmapAllocation allocation = requireTeacherAllocation(allocationId, userId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        if (requirements == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var placements = mongo.find(Query.query(Criteria.where("allocationId").is(allocationId).and("active").is(true)),
                ClassActivityPlacement.class);
        var validated = validateRequirements(requirements, versions.getCurrent(allocation.getRoadmapId()), placements);
        if (Objects.equals(validated, allocation.getRequirements() == null ? List.of() : allocation.getRequirements())) return response(allocation);
        var saved = mongo.findAndModify(Query.query(Criteria.where("_id").is(allocationId).and("classId").is(classId).and("updatedAt").is(allocation.getUpdatedAt())),
                new org.springframework.data.mongodb.core.query.Update().set("requirements", validated).set("updatedAt", Instant.now())
                        .push("events", changeEvent("REQUIREMENTS_UPDATED")),
                org.springframework.data.mongodb.core.FindAndModifyOptions.options().returnNew(true), ClassRoadmapAllocation.class);
        if (saved == null) throw new AppException(ErrorCode.CLASS_ALLOCATION_CONFLICT);
        return response(saved);
    }

    private List<ActivityRequirement> validateRequirements(List<ActivityRequirement> requirements,
            RoadmapPublishedResponse published, List<ClassActivityPlacement> placements) {
        if (requirements == null) return List.of();
        if (requirements.size() > 1000) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (ActivityRequirement requirement : requirements) {
            if (requirement == null || requirement.logicalActivityId() == null || requirement.logicalActivityId().isBlank()
                    || requirement.assetType() == null || requirement.assetId() == null || requirement.assetId().isBlank()
                    || !seen.add(requirement.logicalActivityId()))
                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
            boolean shared = published.attachments() != null && published.attachments().stream().anyMatch(item ->
                    Objects.equals(item.getLogicalActivityId(), requirement.logicalActivityId())
                    && item.getAssetType() == requirement.assetType() && Objects.equals(item.getAssetId(), requirement.assetId()));
            boolean placed = placements.stream().anyMatch(item -> Objects.equals(item.getLogicalActivityId(), requirement.logicalActivityId())
                    && item.getAssetType() == requirement.assetType() && Objects.equals(item.getAssetId(), requirement.assetId()));
            if (!shared && !placed) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
            if (!ClassActivityPublication.isPublished(mongo, published, requirement.assetType(), requirement.assetId()))
                throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        }
        return List.copyOf(requirements);
    }

    private ClassRoadmapAllocation.ChangeEvent changeEvent(String type) {
        return ClassRoadmapAllocation.ChangeEvent.builder().id(UUID.randomUUID().toString()).type(type)
                .createdAt(Instant.now()).deliveryStatus("PENDING").build();
    }
}
