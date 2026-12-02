package com.techmap.classes;

import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/classes/{classId}/allocations/{allocationId}/item-configs")
public class ClassLearningItemConfigController {
    private final MongoTemplate mongo;
    private final ClassRoadmapAllocationService allocations;
    public record Request(String type, String nodeId, String itemId, Instant deadlineAt, Boolean required) {}

    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER','STUDENT')")
    public ApiResponse<List<ClassLearningItemConfig>> list(@PathVariable String classId, @PathVariable String allocationId) {
        allocations.getPublished(classId, allocationId, AuthenticationUtil.getUserIdFromToken());
        return ok(mongo.find(Query.query(Criteria.where("allocationId").is(allocationId)), ClassLearningItemConfig.class));
    }

    @PutMapping
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<ClassLearningItemConfig>> put(@PathVariable String classId, @PathVariable String allocationId,
            @RequestBody Request request) {
        var allocation = allocations.requireTeacherAllocation(allocationId, AuthenticationUtil.getUserIdFromToken());
        if (!Objects.equals(classId, allocation.getClassId()) || request == null || request.type() == null)
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        if (request.deadlineAt() != null && allocation.getStartAt() != null && request.deadlineAt().isBefore(allocation.getStartAt()))
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var published = mongo.findById(allocation.getRoadmapId(), RoadmapPublishedCurrent.class);
        var node = published == null || published.getNodes() == null ? null : published.getNodes().stream()
                .filter(n -> Objects.equals(n.getNodeId(), request.nodeId())).findFirst().orElse(null);
        boolean valid = switch (request.type()) {
            case "CONTENT" -> node != null && request.itemId() == null && node.getContent() != null && !node.getContent().isBlank();
            case "PUBLISHED_RESOURCE" -> node != null && node.getResources() != null && node.getResources().stream()
                    .anyMatch(r -> Objects.equals(r.getResourceId(), request.itemId()) && request.itemId() != null);
            case "CLASS_RESOURCE" -> request.itemId() != null && mongo.exists(Query.query(Criteria.where("_id").is(request.itemId())
                    .and("allocationId").is(allocationId).and("nodeId").is(request.nodeId()).and("active").is(true)), "ClassResourcePlacement");
            default -> false;
        };
        if (!valid) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        // External links have no reliable completion evidence; do not create an unsatisfiable requirement.
        if (Boolean.TRUE.equals(request.required()) && !"CONTENT".equals(request.type())) {
            var placement = "CLASS_RESOURCE".equals(request.type()) ? mongo.findById(request.itemId(), ClassResourcePlacement.class) : null;
            var resource = "PUBLISHED_RESOURCE".equals(request.type())
                    ? node.getResources().stream().filter(r -> Objects.equals(r.getResourceId(), request.itemId())).findFirst().orElse(null)
                    : placement == null ? null : placement.getResource();
            if (resource == null || resource.getFileId() == null || resource.getFileId().isBlank()
                    || request.nodeId() == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        String key = UUID.nameUUIDFromBytes((allocationId + "\n" + request.type() + "\n" + request.nodeId() + "\n" + request.itemId()).getBytes(StandardCharsets.UTF_8)).toString();
        if (request.deadlineAt() == null && request.required() == null) mongo.remove(Query.query(Criteria.where("_id").is(key)), ClassLearningItemConfig.class);
        else mongo.save(new ClassLearningItemConfig(key, allocationId, request.type(), request.nodeId(), request.itemId(), request.deadlineAt(), request.required()));
        return ok(mongo.find(Query.query(Criteria.where("allocationId").is(allocationId)), ClassLearningItemConfig.class));
    }
    private <T> ApiResponse<T> ok(T value) { return ApiResponse.<T>builder().result(value).build(); }
}
