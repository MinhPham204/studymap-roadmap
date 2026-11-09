package com.techmap.roadmap.controller;

import com.techmap.roadmap.dto.response.roadmap.AdminRoadmapMetadataPage;
import com.techmap.roadmap.service.impl.AdminRoadmapOverviewService;
import com.techmap.shared.dto.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequiredArgsConstructor
@RequestMapping("api/admin/operations/roadmaps")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin roadmap operations", description = "Metadata-only roadmap oversight")
public class AdminRoadmapOverviewController {
    private final AdminRoadmapOverviewService overviewService;

    @GetMapping
    @Operation(summary = "Search roadmap metadata without returning private node or file content")
    public ApiResponse<AdminRoadmapMetadataPage> search(
            @RequestParam(required = false) String ownerId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String visibility,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant updatedFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant updatedTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.<AdminRoadmapMetadataPage>builder().result(overviewService.search(ownerId, search,
                visibility, state, updatedFrom, updatedTo, page, size)).build();
    }
}
