package com.techmap.roadmap.controller;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.roadmap.dto.request.roadmapcategory.CreateRoadmapCategoryRequest;
import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import com.techmap.roadmap.service.IRoadmapCategoryService;
import com.techmap.roadmap.audit.AdminAuditOutboxWriter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.security.core.Authentication;

@Slf4j
@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("api/roadmap-category")
@Tag(name = "Roadmap Category controller")
public class RoadmapCategoryController {
    IRoadmapCategoryService roadmapCategoryService;
    AdminAuditOutboxWriter auditOutbox;

    @Operation(summary = "Get all roadmap category", description = "This api is used for get all roadmap categories")
    @PreAuthorize("hasAnyRole('TEACHER', 'ADMIN')")
    @GetMapping
    public ApiResponse<List<RoadmapCategoryResponse>> getAllRoadmapCategories(
            @RequestParam(required = false) String categoryName) {
        return ApiResponse.<List<RoadmapCategoryResponse>>builder()
                .result(roadmapCategoryService.getAllRoadmapCategory(categoryName))
                .message("Get all roadmap categories successfully")
                .build();
    }

    @Operation(summary = "Get roadmap category by id", description = "This api is used for get roadmap category by id")
    @PreAuthorize("hasAnyRole('TEACHER', 'ADMIN')")
    @GetMapping("/{roadmapCategoryId}")
    public ApiResponse<RoadmapCategoryResponse> getRoadmapCategoryById(@PathVariable String roadmapCategoryId) {
        return ApiResponse.<RoadmapCategoryResponse>builder()
                .result(roadmapCategoryService.findRoadmapCategoryById(roadmapCategoryId))
                .message("Get roadmap category successfully")
                .build();
    }

    @Operation(summary = "Create roadmap category", description = "This api is used for create roadmap categories")
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    public ApiResponse<Boolean> createRoadmapCategories(@Valid @RequestBody CreateRoadmapCategoryRequest request, Authentication authentication) {
        return audited(authentication.getName(), "new-category", "ROADMAP_CATEGORY_CREATE", () ->
                ApiResponse.<Boolean>builder()
                        .result(roadmapCategoryService.createRoadmapCategory(request, authentication.getName()))
                        .message("Create roadmap category successfully")
                        .build());
    }

    @Operation(summary = "Update roadmap category", description = "This api is used for update roadmap category")
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/{roadmapCategoryId}")
    public ApiResponse<RoadmapCategoryResponse> updateRoadmapCategory(@PathVariable String roadmapCategoryId,
            @Valid @RequestBody CreateRoadmapCategoryRequest request, Authentication authentication) {
        return audited(authentication.getName(), roadmapCategoryId, "ROADMAP_CATEGORY_UPDATE", () ->
                ApiResponse.<RoadmapCategoryResponse>builder()
                        .result(roadmapCategoryService.updateRoadmapCategory(roadmapCategoryId, request, authentication.getName()))
                        .message("Update roadmap category successfully")
                        .build());
    }

    @Operation(summary = "Delete roadmap category", description = "This api is used for soft delete roadmap category")
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{roadmapCategoryId}")
    public ApiResponse<Boolean> deleteRoadmapCategory(@PathVariable String roadmapCategoryId, Authentication authentication) {
        return audited(authentication.getName(), roadmapCategoryId, "ROADMAP_CATEGORY_DELETE", () ->
                ApiResponse.<Boolean>builder()
                        .result(roadmapCategoryService.deleteRoadmapCategory(roadmapCategoryId, authentication.getName()))
                        .message("Delete roadmap category successfully")
                        .build());
    }

    private <T> ApiResponse<T> audited(String actor, String targetId, String action,
                                       Supplier<ApiResponse<T>> operation) {
        try {
            return operation.get();
        } catch (RuntimeException failure) {
            String errorCode = failure instanceof com.techmap.shared.exception.AppException appException
                    ? appException.getErrorCode().name() : "ROADMAP_CATEGORY_OPERATION_FAILED";
            String eventId = "roadmap.category.rejected." + UUID.randomUUID();
            try {
                auditOutbox.write(eventId, actor, targetId, action, Map.of(), Map.of(), "REJECTED", errorCode);
            } catch (RuntimeException ignored) {
                log.warn("Could not persist rejected category audit eventId={}", eventId);
            }
            throw failure;
        }
    }
}
