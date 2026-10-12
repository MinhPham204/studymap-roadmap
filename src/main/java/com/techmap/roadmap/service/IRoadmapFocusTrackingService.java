package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.dto.request.roadmap.CreateFocusSessionRequest;
import com.techmap.roadmap.dto.request.roadmap.UpdateFocusedMinutesRequest;
import com.techmap.roadmap.dto.response.roadmap.FocusSessionStatisticsResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapFocusTrackingResponse;

public interface IRoadmapFocusTrackingService {
  RoadmapFocusTrackingResponse createFocusSession(String roadmapId, String userId, CreateFocusSessionRequest request);

  RoadmapFocusTrackingResponse updateFocusedMinutes(String sessionId, String userId,
      UpdateFocusedMinutesRequest request);

  PageResponse<RoadmapFocusTrackingResponse> getFocusSessions(String userId, int page, int size);

  FocusSessionStatisticsResponse getFocusSessionStatistics(String userId);
}
