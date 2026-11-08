package com.techmap.classes;

import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapResponse;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.function.Predicate;

import static com.techmap.classes.ClassRoadmapAllocationDtos.*;

@Service
@RequiredArgsConstructor
public class ClassRoadmapAllocationService {
    private final MongoTemplate mongo;
    private final RoadMapRepository roadmaps;
    private final RoadmapVersionService versions;

    /** Discovery does not grant global roadmap permission: each row keeps its allocation identity. */
    public List<RoadmapResponse> listSharedRoadmaps(String userId, String search) {
        List<Classroom> classes = mongo.find(Query.query(Criteria.where("students.userId").is(userId)), Classroom.class);
        Map<String, String> classNames = classes.stream()
                .filter(c -> c.getStudents() != null && c.getStudents().stream()
                        .anyMatch(student -> Objects.equals(student.userId(), userId)))
                .collect(Collectors.toMap(Classroom::getId, c -> Objects.toString(c.getName(), "")));
        if (classNames.isEmpty()) return List.of();

        List<ClassRoadmapAllocation> allocations = mongo.find(Query.query(Criteria.where("classId").in(classNames.keySet()))
                .with(Sort.by("id")), ClassRoadmapAllocation.class);
        List<String> roadmapIds = allocations.stream().map(ClassRoadmapAllocation::getRoadmapId).distinct().toList();
        if (roadmapIds.isEmpty()) return List.of();
        Query sourceQuery = Query.query(Criteria.where("_id").in(roadmapIds).and("is_deleted").is(false));
        sourceQuery.fields().include("ownerId").include("imageUrl");
        Map<String, RoadMap> sources = mongo.find(sourceQuery, RoadMap.class).stream()
                .collect(Collectors.toMap(RoadMap::getId, roadmap -> roadmap));
        if (sources.isEmpty()) return List.of();
        Map<String, RoadmapPublishedResponse> published = versions.getCurrentSummaries(List.copyOf(sources.keySet()));
        Pattern nameSearch = search == null || search.isBlank() ? null
                : Pattern.compile(Pattern.quote(search.trim()), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        return allocations.stream().filter(a -> classNames.containsKey(a.getClassId()) && sources.containsKey(a.getRoadmapId()))
                .filter(a -> nameSearch == null || nameSearch.matcher(published.containsKey(a.getRoadmapId())
                        ? Objects.toString(published.get(a.getRoadmapId()).name(), "") : "Assigned roadmap").find())
                .map(a -> {
                    RoadmapPublishedResponse content = published.get(a.getRoadmapId());
                    RoadMap source = sources.get(a.getRoadmapId());
                    return RoadmapResponse.builder().id(a.getRoadmapId())
                            .classId(a.getClassId()).className(classNames.get(a.getClassId())).allocationId(a.getId())
                            .publishedAvailable(content != null)
                            .name(content == null ? "Assigned roadmap" : content.name())
                            .description(content == null ? "Published content is unavailable. Ask your teacher to publish this roadmap." : content.description())
                            .category(content == null ? null : content.category())
                            .ownerId(source.getOwnerId()).imageUrl(source.getImageUrl())
                            .scope(EAccessStatusRoadmap.GROUP).permission(ERoadMapPermission.VIEW)
                            .nodes(List.of()).edges(List.of()).build();
                }).toList();
    }

    public List<AllocationResponse> list(String classId, String userId) {
        requireClassAccess(classId, userId);
        return mongo.find(Query.query(Criteria.where("classId").is(classId)), ClassRoadmapAllocation.class)
                .stream().map(this::response).toList();
    }

    public AllocationResponse create(String classId, String roadmapId, String userId) {
        requireOwner(classId, userId);
        RoadMap roadmap = requireEditableRoadmap(roadmapId, userId);
        // New allocations follow the roadmap identity and always resolve its current Published content.
        versions.getCurrent(roadmapId);
        Instant now = Instant.now();
        ClassRoadmapAllocation allocation = ClassRoadmapAllocation.builder()
                .id(UUID.randomUUID().toString()).classId(classId).roadmapId(roadmap.getId())
                .roadmapVersionId(null).versionHistory(List.of())
                .assignedBy(userId).createdAt(now).updatedAt(now).build();
        return response(mongo.insert(allocation));
    }

    public PublishedAllocationResponse getPublished(String classId, String allocationId, String userId) {
        requireClassAccess(classId, userId);
        ClassRoadmapAllocation allocation = requireAllocation(classId, allocationId);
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
        if (classroom == null || classroom.getStudents() == null || classroom.getStudents().stream()
                .noneMatch(student -> Objects.equals(student.userId(), userId))) {
            throw new AppException(ErrorCode.FORBIDDEN);
        }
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

    private RoadMap requireEditableRoadmap(String roadmapId, String userId) {
        RoadMap roadmap = roadmaps.findByIdAndIsDeletedFalse(roadmapId)
                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));
        Predicate<ERoadMapPermission> canEdit = permission -> permission == ERoadMapPermission.EDIT || permission == ERoadMapPermission.OWNER;
        boolean permitted = Objects.equals(roadmap.getOwnerId(), userId) || roadmap.getPermissions() != null
                && roadmap.getPermissions().stream().filter(p -> Objects.equals(p.getUserId(), userId))
                .map(RoadMapAccessPermission::getPermission).anyMatch(canEdit);
        if (!permitted) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        return roadmap;
    }

    private AllocationResponse response(ClassRoadmapAllocation value) {
        return new AllocationResponse(value.getId(), value.getClassId(), value.getRoadmapId(),
                value.getRoadmapVersionId(), value.getAssignedBy(), value.getCreatedAt(), value.getUpdatedAt());
    }
}
