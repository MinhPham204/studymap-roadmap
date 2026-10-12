package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.dto.request.roadmap.CreateFocusSessionRequest;
import com.techmap.roadmap.dto.request.roadmap.UpdateFocusedMinutesRequest;
import com.techmap.roadmap.dto.response.roadmap.FocusSessionStatisticsResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapFocusTrackingResponse;
import com.techmap.roadmap.entity.RoadmapFocusTracking;
import com.techmap.roadmap.repository.impl.RoadmapFocusTrackingRepository;
import com.techmap.roadmap.service.IRoadmapFocusTrackingService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional
public class RoadmapFocusTrackingService implements IRoadmapFocusTrackingService {

  RoadmapFocusTrackingRepository roadmapFocusTrackingRepository;

  @Override
  public RoadmapFocusTrackingResponse createFocusSession(String roadmapId, String userId,
      CreateFocusSessionRequest request) {
    RoadmapFocusTracking tracking = roadmapFocusTrackingRepository.save(
        RoadmapFocusTracking.builder()
            .roadmapId(roadmapId)
            .userId(userId)
            .claimTargetMinutes(safeValue(request.getClaimTargetMinutes()))
            .focusedMinutes(0)
            .build());

    return toResponse(tracking);
  }

  @Override
  public RoadmapFocusTrackingResponse updateFocusedMinutes(String sessionId, String userId,
      UpdateFocusedMinutesRequest request) {
    RoadmapFocusTracking tracking = roadmapFocusTrackingRepository.findByIdAndUserIdAndIsDeletedFalse(sessionId, userId)
        .orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));

    tracking.setFocusedMinutes(safeValue(request.getFocusedMinutes()));
    return toResponse(roadmapFocusTrackingRepository.save(tracking));
  }

  @Override
  public PageResponse<RoadmapFocusTrackingResponse> getFocusSessions(String userId, int page, int size) {
    Pageable pageable = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "createdDate"));
    Page<RoadmapFocusTracking> focusSessionPage = roadmapFocusTrackingRepository
        .findAllByUserIdAndIsDeletedFalse(userId, pageable);

    return PageResponse.<RoadmapFocusTrackingResponse>builder()
        .currentPage(page)
        .pageSize(size)
        .totalPages(focusSessionPage.getTotalPages())
        .totalElements(focusSessionPage.getTotalElements())
        .data(focusSessionPage.getContent().stream().map(this::toResponse).toList())
        .build();
  }

  @Override
  public FocusSessionStatisticsResponse getFocusSessionStatistics(String userId) {
    List<RoadmapFocusTracking> sessions = roadmapFocusTrackingRepository.findAllByUserIdAndIsDeletedFalse(userId);

    long totalSessions = sessions.size();
    long trashSessions = sessions.stream()
        .filter(session -> safeValue(session.getClaimTargetMinutes()) == 0)
        .count();
    long validSessions = totalSessions - trashSessions;
    long reachedClaimSessions = sessions.stream()
        .filter(session -> {
          int target = safeValue(session.getClaimTargetMinutes());
          int focused = safeValue(session.getFocusedMinutes());
          return target > 0 && focused >= target;
        })
        .count();
    int totalFocusedMinutes = sessions.stream()
        .mapToInt(session -> safeValue(session.getFocusedMinutes()))
        .sum();
    int totalClaimTargetMinutes = sessions.stream()
        .mapToInt(session -> safeValue(session.getClaimTargetMinutes()))
        .sum();

    return FocusSessionStatisticsResponse.builder()
        .totalSessions(totalSessions)
        .validSessions(validSessions)
        .trashSessions(trashSessions)
        .reachedClaimSessions(reachedClaimSessions)
        .totalFocusedMinutes(totalFocusedMinutes)
        .totalClaimTargetMinutes(totalClaimTargetMinutes)
        .build();
  }

  private RoadmapFocusTrackingResponse toResponse(RoadmapFocusTracking tracking) {
    int target = safeValue(tracking.getClaimTargetMinutes());
    int focused = safeValue(tracking.getFocusedMinutes());

    return RoadmapFocusTrackingResponse.builder()
        .id(tracking.getId())
        .roadmapId(tracking.getRoadmapId())
        .userId(tracking.getUserId())
        .claimTargetMinutes(target)
        .focusedMinutes(focused)
        .claimReached(target > 0 && focused >= target)
        .trashSession(target == 0)
        .createdDate(tracking.getCreatedDate())
        .build();
  }

  private int safeValue(Integer value) {
    return value == null ? 0 : value;
  }
}
