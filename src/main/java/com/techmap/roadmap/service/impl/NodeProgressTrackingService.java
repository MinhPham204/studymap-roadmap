package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.request.roadmap.NodeTrackingUpdateRequest;
import com.techmap.roadmap.dto.response.roadmap.NodeTrackingResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapTrackingProgressResponse;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.mapper.RoadmapMapper;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import com.techmap.roadmap.service.INodeProgressTrackingService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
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

    @Override
    public RoadmapTrackingProgressResponse getTracking(String roadmapId, String userId) {
        List<NodeProgressTracking> trackings = progressRepo.findAllByUserIdAndRoadmapId(userId, roadmapId);
        List<NodeTrackingResponse> trackingResponses = trackings.stream().map(
                t -> roadmapMapper.toNodeTrackingResponse(t)).toList();
        return RoadmapTrackingProgressResponse.builder().roadmapId(roadmapId).nodeTrackingStatus(trackingResponses)
                .build();
    }

    @Override
    public NodeTrackingResponse getStatusOfANode(String roadmapId, String userId, String nodeId) {
        NodeProgressTracking nodeProgressTracking = progressRepo.findByUserIdAndNodeIdAndRoadmapId(userId, nodeId,
                roadmapId);
        return roadmapMapper.toNodeTrackingResponse(nodeProgressTracking);
    }

    @Override
    public boolean updateTracking(String roadmapId, String userId, NodeTrackingUpdateRequest request) {

        if (request == null || request.getNodeId() == null || request.getNodeId().isBlank() || request.getStatus() == null) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        if (request.getStatus() == ENodeStatus.DONE) {
            throw new AppException(ErrorCode.COMPLETION_EVIDENCE_REQUIRED);
        }

        NodeProgressTracking progress = progressRepo.findByUserIdAndRoadmapIdAndNodeId(userId, roadmapId,
                request.getNodeId());

        if (progress == null) {
            progress = NodeProgressTracking.builder()
                    .trackingStatus(request.getStatus())
                    .roadmapId(roadmapId)
                    .nodeId(request.getNodeId())
                    .userId(userId)
                    .build();
        }

        progress.setTrackingStatus(request.getStatus());
        progressRepo.save(progress);

        return true;
    }

    @Override
    public boolean resetTracking(String roadmapId, String userId) {

        List<NodeProgressTracking> progressList = progressRepo.findAllByUserIdAndRoadmapId(userId, roadmapId);

        if (progressList.isEmpty())
            return false;

        progressList.forEach(p -> p.setTrackingStatus(ENodeStatus.PENDING));
        progressRepo.saveAll(progressList);

        return true;
    }

    @Override
    public boolean markAllDone(String roadmapId, String userId) {
        throw new AppException(ErrorCode.BULK_COMPLETION_RETIRED);
    }
}
