package com.techmap.classes;

import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.grpc.client.IStorageGrpcClient;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.roadmap.service.impl.RoadmapFileReferenceClient;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/classes/{classId}/allocations/{allocationId}/resources")
public class ClassResourcePlacementController {
    private final MongoTemplate mongo;
    private final ClassRoadmapAllocationService allocations;
    private final RoadmapVersionService versions;
    private final IStorageGrpcClient storage;
    private final RoadmapFileReferenceClient fileReferences;

    public record CreateRequest(String scope, String nodeId, ResourceNode resource) {}

    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER','STUDENT')")
    public ApiResponse<List<ClassResourcePlacement>> list(@PathVariable String classId, @PathVariable String allocationId) {
        allocations.getPublished(classId, allocationId, AuthenticationUtil.getUserIdFromToken());
        return ok(mongo.find(Query.query(Criteria.where("allocationId").is(allocationId).and("active").is(true)), ClassResourcePlacement.class));
    }

    @PostMapping
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassResourcePlacement> create(@PathVariable String classId, @PathVariable String allocationId, @RequestBody CreateRequest request) {
        String userId = AuthenticationUtil.getUserIdFromToken();
        var allocation = allocations.requireTeacherAllocation(allocationId, userId);
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        if (request == null || request.resource() == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var nodes = versions.getCurrent(allocation.getRoadmapId()).nodes();
        if (!("ROADMAP".equals(request.scope()) && request.nodeId() == null || "NODE".equals(request.scope()) && request.nodeId() != null && nodes != null && nodes.stream().anyMatch(n -> Objects.equals(n.getNodeId(), request.nodeId())))) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        ResourceNode resource = request.resource();
        String id = UUID.randomUUID().toString();
        resource.setResourceId(id);
        if (!resource.isValidResource()) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        // Required resources must have a completion path in the existing node tracker.
        if (Boolean.TRUE.equals(resource.getRequired())
                && (!"NODE".equals(request.scope()) || resource.getFileId() == null || resource.getFileId().isBlank()))
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        if (resource.getFileId() != null) {
            var info = storage.getFileInfo(resource.getFileId());
            if (info == null || !info.found() || !Objects.equals(userId, info.ownerId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
            // Storage uses roadmap references for direct file authorization. Fail before
            // inserting a placement if this file cannot be resolved through that path.
            fileReferences.grant(allocation.getRoadmapId(), allocation.getRoadmapId(), userId, List.of(resource.getFileId()));
        }
        return ok(mongo.insert(ClassResourcePlacement.builder().id(id).allocationId(allocationId).roadmapId(allocation.getRoadmapId()).scope(request.scope()).nodeId(request.nodeId()).resource(resource).active(true).build()));
    }

    @DeleteMapping("/{placementId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassResourcePlacement> remove(@PathVariable String classId, @PathVariable String allocationId, @PathVariable String placementId) {
        var allocation = allocations.requireTeacherAllocation(allocationId, AuthenticationUtil.getUserIdFromToken());
        if (!Objects.equals(classId, allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        var placement = mongo.findOne(Query.query(Criteria.where("_id").is(placementId).and("allocationId").is(allocationId)), ClassResourcePlacement.class);
        if (placement == null) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        placement.setActive(false);
        return ok(mongo.save(placement));
    }
    private <T> ApiResponse<T> ok(T value) { return ApiResponse.<T>builder().result(value).build(); }
}
