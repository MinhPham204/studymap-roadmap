package com.techmap.learning.controller;

import com.techmap.learning.service.RoadmapAssetUsageService;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.utils.AuthenticationUtil;
import com.techmap.shared.dto.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("api/v1/content")
public class RoadmapAssetUsageController {
    private final RoadmapAssetUsageService service;

    @GetMapping("/{assetType}/{assetId}/usage")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<RoadmapAssetUsageService.AssetUsage>> usage(
            @PathVariable RoadmapActivityAttachment.AssetType assetType, @PathVariable String assetId) {
        return ApiResponse.<List<RoadmapAssetUsageService.AssetUsage>>builder()
                .result(service.list(assetType, assetId, AuthenticationUtil.getUserIdFromToken())).build();
    }
}
