package com.techmap.classes;

import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.enums.ERoadMapPermission;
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
        var groupIds = assignments.stream().map(ClassRoadmapAllocation::getGroupId).filter(Objects::nonNull).distinct().toList();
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
                    .classId(assignment.getClassId()).className(classrooms.get(assignment.getClassId()).getName())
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

    List<AllocationActivity> learningInventory(ClassRoadmapAllocation allocation) {
        String allocationId = allocation.getId();
        var published = versions.getCurrent(allocation.getRoadmapId());
        var placements = mongo.find(Query.query(Criteria.where("allocationId").is(allocationId).and("active").is(true)), ClassActivityPlacement.class);
        var effective = placements.stream().filter(item -> published.placementResolutions() == null
                || published.placementResolutions().stream().noneMatch(resolution -> Objects.equals(resolution.getAllocationId(), allocationId)
                    && Objects.equals(resolution.getPlacementId(), item.getId()) && "HIDE".equals(resolution.getAction())))
                .filter(item -> ClassActivityPublication.isPublished(mongo, published, item.getAssetType(), item.getAssetId())).toList();
        java.util.Map<String, AllocationActivity> items = new java.util.LinkedHashMap<>();
        if (published.attachments() != null) for (var item : published.attachments()) {
            if (ClassActivityPublication.isPublished(mongo, published, item.getAssetType(), item.getAssetId()))
                putLearningItem(items, allocation, item.getLogicalActivityId(), null, item.getNodeId(), item.getAssetType(), item.getAssetId());
        }
        for (var item : effective) {
            String nodeId = item.getNodeId();
            if (published.placementResolutions() != null) for (var resolution : published.placementResolutions()) {
                if (Objects.equals(resolution.getAllocationId(), allocationId) && Objects.equals(resolution.getPlacementId(), item.getId())
                        && "MOVE_TO_NODE".equals(resolution.getAction())) nodeId = resolution.getTargetNodeId();
            }
            putLearningItem(items, allocation, item.getLogicalActivityId(), item.getId(), nodeId, item.getAssetType(), item.getAssetId());
        }
        return List.copyOf(items.values());
    }

    private void putLearningItem(java.util.Map<String, AllocationActivity> items, ClassRoadmapAllocation allocation,
            String logicalId, String placementId, String nodeId, com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType type, String assetId) {
        if (logicalId == null || logicalId.isBlank()) return;
        String title = switch (type) {
            case QUIZ -> mongo.findById(assetId, com.techmap.learning.entity.Quiz.class).getTitle();
            case ASSIGNMENT -> mongo.findById(assetId, com.techmap.learning.entity.Assignment.class).getTitle();
            case FLASHCARD -> mongo.findById(assetId, com.techmap.learning.entity.FlashcardSet.class).getTitle();
        };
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
        Instant nodeDeadline = nodeId == null || allocation.getNodeDeadlines() == null ? null : allocation.getNodeDeadlines().get(nodeId);
        Instant activityDeadline = logicalActivityId == null || allocation.getActivityDeadlines() == null ? null : allocation.getActivityDeadlines().get(logicalActivityId);
        if (activityDeadline != null) return new EffectiveSchedule(allocation.getStartAt(), activityDeadline);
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
