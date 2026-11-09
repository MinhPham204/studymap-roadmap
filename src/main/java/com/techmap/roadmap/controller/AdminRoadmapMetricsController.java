package com.techmap.roadmap.controller;

import com.techmap.roadmap.service.impl.AdminRoadmapMetricsService;
import com.techmap.shared.dto.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import com.techmap.roadmap.entity.ExcelImportJob;
import com.techmap.roadmap.enums.EImportJobStatus;
import com.techmap.roadmap.repository.impl.ExcelImportJobRepository;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("api/admin/operations/metrics")
@PreAuthorize("hasRole('ADMIN')")
public class AdminRoadmapMetricsController {
    private final AdminRoadmapMetricsService metricsService;
    private final ExcelImportJobRepository jobRepository;

    @GetMapping
    public ApiResponse<AdminRoadmapMetricsService.Metrics> get() {
        return ApiResponse.<AdminRoadmapMetricsService.Metrics>builder().result(metricsService.get()).build();
    }

    public record FailedJob(String jobId, String roadmapId, String requestedBy, String status,
                            int failureCount, LocalDateTime createdAt, LocalDateTime completedAt) {}
    public record FailedJobPage(List<FailedJob> content, long totalElements, int page, int size,
                                int totalPages, Instant asOf) {}

    @GetMapping("/failed-jobs")
    public ApiResponse<FailedJobPage> failedJobs(@RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 100) throw new IllegalArgumentException("Invalid page request");
        Page<ExcelImportJob> result = jobRepository.findByStatusOrderByCreatedAtDesc(EImportJobStatus.FAILED,
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
        List<FailedJob> rows = result.getContent().stream().map(job -> new FailedJob(job.getId(), job.getRoadmapId(),
                job.getRequestedBy(), job.getStatus().name(), job.getFailureCount(), job.getCreatedAt(), job.getCompletedAt())).toList();
        return ApiResponse.<FailedJobPage>builder().result(new FailedJobPage(rows, result.getTotalElements(),
                page, size, result.getTotalPages(), Instant.now())).build();
    }
}
