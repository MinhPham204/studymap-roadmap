package com.techmap.roadmap.controller;

import com.techmap.roadmap.config.aop.annotation.RequireEditAccess;
import com.techmap.roadmap.dto.response.roadmap.RoadmapDraftResponse;
import com.techmap.roadmap.dto.request.roadmap.AttachRoadmapActivityRequest;
import com.techmap.roadmap.service.impl.RoadmapDraftService;
import com.techmap.shared.dto.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequiredArgsConstructor
@RequestMapping("api/roadmap/{roadmapId}/draft")
public class RoadmapDraftController {
    private final RoadmapDraftService draftService;
    private final com.techmap.roadmap.service.impl.RoadmapActivityCreationService activityCreationService;

    @GetMapping
    @PreAuthorize("hasRole('TEACHER')")
    @RequireEditAccess(roadmapIdParam = "roadmapId")
    public ApiResponse<RoadmapDraftResponse> getDraft(@PathVariable String roadmapId) {
        return ApiResponse.<RoadmapDraftResponse>builder()
                .result(draftService.getOrInitialize(roadmapId))
                .build();
    }

    @PostMapping("/attachments")
    @PreAuthorize("hasRole('TEACHER')")
    @RequireEditAccess(roadmapIdParam = "roadmapId")
    public ApiResponse<RoadmapDraftResponse> attachActivity(@PathVariable String roadmapId,
            @Valid @RequestBody AttachRoadmapActivityRequest request) {
        return ApiResponse.<RoadmapDraftResponse>builder().result(draftService.attachActivity(roadmapId, request,
                com.techmap.roadmap.utils.AuthenticationUtil.getUserIdFromToken())).build();
    }

    @PostMapping("/attachments/create")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('TEACHER')")
    @RequireEditAccess(roadmapIdParam = "roadmapId")
    public ApiResponse<com.techmap.roadmap.dto.response.roadmap.CreatedRoadmapActivityResponse> createAndAttachActivity(
            @PathVariable String roadmapId,
            @Valid @RequestBody com.techmap.roadmap.dto.request.roadmap.CreateAndAttachRoadmapActivityRequest request) {
        return ApiResponse.<com.techmap.roadmap.dto.response.roadmap.CreatedRoadmapActivityResponse>builder()
                .result(activityCreationService.createAndAttach(roadmapId, request,
                        com.techmap.roadmap.utils.AuthenticationUtil.getUserIdFromToken()))
                .message("Activity created and attached to Draft")
                .build();
    }

    @PatchMapping("/attachments/{logicalActivityId}")
    @PreAuthorize("hasRole('TEACHER')")
    @RequireEditAccess(roadmapIdParam = "roadmapId")
    public ApiResponse<RoadmapDraftResponse> replaceActivity(@PathVariable String roadmapId,
            @PathVariable String logicalActivityId,
            @Valid @RequestBody com.techmap.roadmap.dto.request.roadmap.ReplaceDraftActivityRequest request) {
        return ApiResponse.<RoadmapDraftResponse>builder().result(draftService.replaceActivity(roadmapId,
                logicalActivityId, request, com.techmap.roadmap.utils.AuthenticationUtil.getUserIdFromToken())).build();
    }

    @DeleteMapping("/attachments/{logicalActivityId}")
    @PreAuthorize("hasRole('TEACHER')")
    @RequireEditAccess(roadmapIdParam = "roadmapId")
    public ApiResponse<RoadmapDraftResponse> detachQuiz(@PathVariable String roadmapId,
            @PathVariable String logicalActivityId,
            @Valid @RequestBody com.techmap.roadmap.dto.request.roadmap.DetachDraftQuizRequest request) {
        return ApiResponse.<RoadmapDraftResponse>builder().result(draftService.detachNodeQuiz(roadmapId,
                logicalActivityId, request, com.techmap.roadmap.utils.AuthenticationUtil.getUserIdFromToken())).build();
    }

    @PostMapping("/attachments/{logicalActivityId}/quiz-copy")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('TEACHER')")
    @RequireEditAccess(roadmapIdParam = "roadmapId")
    public ApiResponse<com.techmap.roadmap.dto.response.roadmap.CreatedRoadmapActivityResponse> createAndReplaceDraftQuiz(
            @PathVariable String roadmapId,
            @PathVariable String logicalActivityId,
            @Valid @RequestBody com.techmap.roadmap.dto.request.roadmap.CreateAndReplaceDraftQuizRequest request) {
        return ApiResponse.<com.techmap.roadmap.dto.response.roadmap.CreatedRoadmapActivityResponse>builder()
                .result(activityCreationService.createAndReplaceDraftQuiz(roadmapId, logicalActivityId, request,
                        com.techmap.roadmap.utils.AuthenticationUtil.getUserIdFromToken()))
                .message("Quiz copied and replaced in Draft")
                .build();
    }
}
