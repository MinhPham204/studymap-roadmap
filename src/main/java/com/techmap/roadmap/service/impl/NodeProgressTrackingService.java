package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.request.roadmap.NodeTrackingUpdateRequest;
import com.techmap.roadmap.dto.response.roadmap.NodeTrackingResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapTrackingProgressResponse;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.mapper.RoadmapMapper;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import com.techmap.roadmap.service.INodeProgressTrackingService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.learning.mylearning.MyLearningAccess;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional
public class NodeProgressTrackingService implements INodeProgressTrackingService {

    RoadmapUserNodeStatusRepository progressRepo;
    RoadmapMapper roadmapMapper;
    ClassRoadmapAllocationService allocations;
    MyLearningAccess learningAccess;

    @Override
    public RoadmapTrackingProgressResponse getTracking(String roadmapId, String userId) {
        var source = learningAccess.load(userId, roadmapId, null);
        List<NodeProgressTracking> trackings = progressRepo.findAllByUserIdAndRoadmapIdAndAllocationIdIsNull(userId, roadmapId);
        var byNode = trackings.stream().collect(java.util.stream.Collectors.toMap(
                NodeProgressTracking::getNodeId, t -> t, (first, duplicate) -> first));
        List<NodeTrackingResponse> trackingResponses = (source.published().nodes() == null ? java.util.List.<com.techmap.roadmap.entity.Node>of() : source.published().nodes()).stream().map(node -> {
            var progress = byNode.get(node.getNodeId());
            return progress == null ? NodeTrackingResponse.builder().nodeId(node.getNodeId()).trackingStatus(ENodeStatus.PENDING).build()
                    : roadmapMapper.toNodeTrackingResponse(progress);
        }).toList();
        return RoadmapTrackingProgressResponse.builder().roadmapId(roadmapId).nodeTrackingStatus(trackingResponses)
                .build();
    }

    @Override
    public RoadmapTrackingProgressResponse getTracking(String roadmapId, String userId, String allocationId) {
        if (allocationId == null || allocationId.isBlank()) return getTracking(roadmapId, userId);
        ClassRoadmapAllocation allocation = allocations.requireLearnerAllocationForRoadmap(allocationId, roadmapId, userId);
        List<NodeProgressTracking> trackings = progressRepo.findAllByUserIdAndRoadmapIdAndAllocationIdAndRoadmapVersionId(
                userId, roadmapId, allocationId, allocation.getRoadmapVersionId());
        List<NodeTrackingResponse> trackingResponses = trackings.stream().map(roadmapMapper::toNodeTrackingResponse).toList();
        return RoadmapTrackingProgressResponse.builder().roadmapId(roadmapId).allocationId(allocationId)
                .roadmapVersionId(allocation.getRoadmapVersionId()).nodeTrackingStatus(trackingResponses).build();
    }

    @Override
    public RoadmapTrackingProgressResponse getTrackingVersion(String roadmapId, String userId, String allocationId,
                                                               String roadmapVersionId) {
        ClassRoadmapAllocation allocation = allocations.requireHistoricalLearnerVersion(
                allocationId, roadmapId, roadmapVersionId, userId);
        List<NodeProgressTracking> trackings = progressRepo.findAllByUserIdAndRoadmapIdAndAllocationIdAndRoadmapVersionId(
                userId, roadmapId, allocation.getId(), roadmapVersionId);
        List<NodeTrackingResponse> trackingResponses = trackings.stream().map(roadmapMapper::toNodeTrackingResponse).toList();
        return RoadmapTrackingProgressResponse.builder().roadmapId(roadmapId).allocationId(allocationId)
                .roadmapVersionId(roadmapVersionId).nodeTrackingStatus(trackingResponses).build();
    }

    @Override
    public NodeTrackingResponse getStatusOfANode(String roadmapId, String userId, String nodeId) {
        learningAccess.node(learningAccess.load(userId, roadmapId, null), nodeId);
        NodeProgressTracking nodeProgressTracking = progressRepo.findByUserIdAndRoadmapIdAndNodeIdAndAllocationIdIsNull(userId, roadmapId, nodeId);
        return roadmapMapper.toNodeTrackingResponse(nodeProgressTracking);
    }

    @Override
    public NodeTrackingResponse getStatusOfANode(String roadmapId, String userId, String nodeId, String allocationId) {
        if (allocationId == null || allocationId.isBlank()) return getStatusOfANode(roadmapId, userId, nodeId);
        ClassRoadmapAllocation allocation = allocations.requireLearnerAllocationForRoadmap(allocationId, roadmapId, userId);
        return roadmapMapper.toNodeTrackingResponse(progressRepo.findByUserIdAndRoadmapIdAndNodeIdAndAllocationIdAndRoadmapVersionId(
                userId, roadmapId, nodeId, allocation.getId(), allocation.getRoadmapVersionId()));
    }

    @Override
    public boolean updateTracking(String roadmapId, String userId, NodeTrackingUpdateRequest request) {

        if (request == null || request.getNodeId() == null || request.getNodeId().isBlank() || request.getStatus() == null) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        if (request.getStatus() == ENodeStatus.DONE) {
            throw new AppException(ErrorCode.COMPLETION_EVIDENCE_REQUIRED);
        }

        ClassRoadmapAllocation allocation = request.getAllocationId() == null || request.getAllocationId().isBlank()
                ? null : allocations.requireLearnerAllocationForRoadmap(request.getAllocationId(), roadmapId, userId);
        if (allocation == null) learningAccess.node(learningAccess.load(userId, roadmapId, null), request.getNodeId());
        NodeProgressTracking progress = allocation == null
                ? progressRepo.findByUserIdAndRoadmapIdAndNodeIdAndAllocationIdIsNull(userId, roadmapId, request.getNodeId())
                : progressRepo.findByUserIdAndRoadmapIdAndNodeIdAndAllocationIdAndRoadmapVersionId(
                        userId, roadmapId, request.getNodeId(), allocation.getId(), allocation.getRoadmapVersionId());

        if (progress == null) {
            progress = NodeProgressTracking.builder()
                    .trackingStatus(request.getStatus())
                    .roadmapId(roadmapId)
                    .nodeId(request.getNodeId())
                    .userId(userId)
                    .allocationId(allocation == null ? null : allocation.getId())
                    .roadmapVersionId(allocation == null ? null : allocation.getRoadmapVersionId())
                    .build();
        }

        progress.setTrackingStatus(request.getStatus());
        progress.setCompletionSource(null);
        progressRepo.save(progress);

        return true;
    }

    @Override
    public boolean resetTracking(String roadmapId, String userId) {
        learningAccess.load(userId, roadmapId, null);

        List<NodeProgressTracking> progressList = progressRepo.findAllByUserIdAndRoadmapIdAndAllocationIdIsNull(userId, roadmapId);

        if (progressList.isEmpty())
            return false;

        progressList.forEach(p -> { p.setTrackingStatus(ENodeStatus.PENDING); p.setCompletionSource(null); });
        progressRepo.saveAll(progressList);

        return true;
    }

    @Override
    public boolean resetTracking(String roadmapId, String userId, String allocationId) {
        if (allocationId == null || allocationId.isBlank()) return resetTracking(roadmapId, userId);
        ClassRoadmapAllocation allocation = allocations.requireLearnerAllocationForRoadmap(allocationId, roadmapId, userId);
        List<NodeProgressTracking> progressList = progressRepo.findAllByUserIdAndRoadmapIdAndAllocationIdAndRoadmapVersionId(
                userId, roadmapId, allocationId, allocation.getRoadmapVersionId());
        if (progressList.isEmpty()) return false;
        progressList.forEach(progress -> { progress.setTrackingStatus(ENodeStatus.PENDING); progress.setCompletionSource(null); });
        progressRepo.saveAll(progressList);
        return true;
    }

    @Override
    public boolean markAllDone(String roadmapId, String userId) {
        throw new AppException(ErrorCode.BULK_COMPLETION_RETIRED);
    }
}
