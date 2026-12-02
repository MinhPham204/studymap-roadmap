package com.techmap.learning.mylearning;

import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class MyLearningAccess {
    private final RoadMapRepository roadmaps;
    private final RoadmapVersionService versions;
    private final ClassRoadmapAllocationService allocations;

    public record Source(RoadmapPublishedResponse published, String classId, String imageUrl) {
        public Source(RoadmapPublishedResponse published, String classId) { this(published, classId, null); }
    }

    public java.util.List<com.techmap.roadmap.dto.response.roadmap.RoadmapResponse> classRoadmaps(String userId) {
        return allocations.listSharedRoadmaps(userId, null);
    }

    public Source load(String userId, String roadmapId, String allocationId) {
        var roadmap = roadmaps.findByIdAndIsDeletedFalse(roadmapId)
                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));
        String classId = null;
        if (allocationId != null && !allocationId.isBlank()) {
            classId = allocations.requireLearnerAllocationForRoadmap(allocationId, roadmapId, userId).getClassId();
        } else {
            boolean permitted = Objects.equals(userId, roadmap.getOwnerId())
                    || roadmap.getScope() == EAccessStatusRoadmap.PUBLIC
                    || (roadmap.getPermissions() != null && roadmap.getPermissions().stream().anyMatch(p ->
                        Objects.equals(userId, p.getUserId()) &&
                        (p.getPermission() == ERoadMapPermission.VIEW || p.getPermission() == ERoadMapPermission.EDIT)));
            if (!permitted) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        }
        return new Source(versions.getCurrent(roadmapId), classId, roadmap.getImageUrl());
    }

    public Node node(Source source, String nodeId) {
        if (source.published().nodes() != null) {
            return source.published().nodes().stream().filter(n -> Objects.equals(nodeId,n.getNodeId()))
                    .findFirst().orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));
        }
        throw new AppException(ErrorCode.RESOURCE_NOT_FOUND);
    }
}
