package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.request.roadmap.*;
import com.techmap.roadmap.dto.request.socket.DeleteEdgeSocketRequest;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.dto.response.roadmap.CreateRoadMapResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapDetailResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapResponse;
import com.techmap.roadmap.dto.response.roadmap.UpdateImageResponse;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ECreationSource;

import java.util.List;

public interface IRoadMapService {
    CreateRoadMapResponse create(CreateRoadMapRequest roadmapRequest);

    CreateRoadMapResponse createFromAiGenerated(AIGeneratedRoadmapImportRequest roadmapRequest);

    Boolean updateStatusOfNode(String roadmapID, NodeStatusRequest nodeStatusRequest);

    /** categoryId and sort (updated | name) are optional; null keeps the previous order and filtering. */
    PageResponse<RoadmapResponse> getMyRoadMap(int page, int size, String search,
            ECreationSource creationSource, boolean node, boolean edge, String categoryId, String sort);

    PageResponse<RoadmapResponse> getAccessibleRoadmaps(int page, int size, String search,
            String categoryId, String sort);

    PageResponse<RoadmapResponse> getPublicRoadmaps(int page, int size, String search,
            String categoryId, String sort);

    RoadmapDetailResponse getRoadmapById(String id);

    RoadmapDetailResponse getPublicRoadmapById(String id);

    // Only owner can delete roadmap
    Boolean deleteRoadMap(String roadmapId);

    Boolean deleteAEdgeOfRoadmap(DeleteEdgeSocketRequest request);

    Boolean deleteANodeOfRoadmap(String roadmapId, String edgeId);

    Boolean updateANodeOfRoadmap(String roadmapId, NodeRequest nodeRequest);

    Boolean updateAEdgeOfRoadmap(String roadmapId, EdgeRequest edgeRequest);

    Boolean updateInfomationOfRoadmap(String roadmapId, RoadmapInfoRequest roadmapInfoRequest);

    RoadmapResponse updateRoadmapScope(String roadmapId, EAccessStatusRoadmap scope);

    List<RoadMapAccessPermission> getAllPermissionOfRoadmap(String userId);

    UpdateImageResponse updateImageOfRoadmap(String roadmapId, UpdateRoadmapImageRequest request);

    PageResponse<RoadmapResponse> getRoadmapByUserId(String userId, int page, int size, String search,
                                                     ECreationSource creationSource, boolean node, boolean edge);
}
