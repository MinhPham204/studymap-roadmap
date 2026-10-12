package com.techmap.roadmap.service.impl;

import com.memap.grpc.profile.UserProfileResponse;
import com.techmap.roadmap.dto.request.excelimport.ImportRowData;
import com.techmap.roadmap.dto.request.excelimport.ParsedExcelResult;
import com.techmap.roadmap.dto.response.excelimport.ExcelImportJobResponse;
import com.techmap.roadmap.entity.ExcelImportJob;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.EImportJobStatus;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.roadmap.repository.impl.ExcelImportJobRepository;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.IExcelImportService;
import com.techmap.roadmap.service.IExcelParsingService;
import com.techmap.shared.enums.ERole;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExcelImportServiceImpl implements IExcelImportService {

    private final ExcelImportJobRepository importJobRepository;
    private final RoadMapRepository roadMapRepository;
    private final IExcelParsingService excelParsingService;
    private final IProfileGrpcClient profileGrpcClient;
    private final NotificationStreamPublisher notificationStreamPublisher;

    @Override
    @Transactional
    public ExcelImportJobResponse createImportJob(String roadmapId, String requestedBy, MultipartFile file) {
        RoadMap roadmap = roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)
                .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));

        if (!roadmap.getOwnerId().equals(requestedBy)) {
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        }

        ParsedExcelResult parsedResult = excelParsingService.parseExcelFile(file);

        ExcelImportJob job = ExcelImportJob.builder()
                .roadmapId(roadmapId)
                .requestedBy(requestedBy)
                .status(EImportJobStatus.PENDING)
                .totalRows(parsedResult.getRows().size())
                .successCount(0)
                .failureCount(parsedResult.getErrors().size())
                .errors(parsedResult.getErrors().stream()
                        .map(e -> ExcelImportJob.ImportError.builder()
                                .rowIndex(e.getRowIndex())
                                .email(e.getEmail())
                                .errorMessage(e.getErrorMessage())
                                .build())
                        .collect(Collectors.toList()))
                .createdAt(LocalDateTime.now())
                .build();

        ExcelImportJob savedJob = importJobRepository.save(job);

        processImportJobAsync(savedJob.getId(), parsedResult.getRows(), roadmap);

        return toJobResponse(savedJob);
    }

    @Async("importJobExecutor")
    public void processImportJobAsync(String jobId, List<ImportRowData> rows, RoadMap roadmap) {
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        ExcelImportJob job = importJobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return;
        }

        job.setStatus(EImportJobStatus.PROCESSING);
        importJobRepository.save(job);

        int successCount = 0;
        int failureCount = 0;
        List<ExcelImportJob.ImportError> errors = new ArrayList<>(job.getErrors());

        List<RoadMapAccessPermission> permissionsToAdd = new ArrayList<>();

        for (ImportRowData row : rows) {
            try {
                UserProfileResponse userResponse = profileGrpcClient.getUserByEmail(row.getEmail());

                if (!userResponse.getFound()) {
                    errors.add(ExcelImportJob.ImportError.builder()
                            .rowIndex(0)
                            .email(row.getEmail())
                            .errorMessage("User not found")
                            .build());
                    failureCount++;
                    continue;
                }

                String userId = userResponse.getUserId();

                ERoadMapPermission permission = row.getPermission();
                if (permission == null) {
                    permission = ERoadMapPermission.VIEW;
                }

                ERole role = row.getRole();
                if (role == null && permission == ERoadMapPermission.EDIT) {
                    role = ERole.TEACHER;
                } else if (role == null && permission == ERoadMapPermission.VIEW) {
                    role = ERole.STUDENT;
                }

                Optional<RoadMapAccessPermission> existingOpt = roadmap.getPermissions().stream()
                        .filter(p -> p.getUserId().equals(userId))
                        .findFirst();

                if (existingOpt.isPresent()) {
                    RoadMapAccessPermission existing = existingOpt.get();
                    existing.setPermission(permission);
                    existing.setRole(role);
                } else {
                    RoadMapAccessPermission newPerm = RoadMapAccessPermission.builder()
                            .userId(userId)
                            .permission(permission)
                            .role(role)
                            .build();
                    roadmap.getPermissions().add(newPerm);
                }

                notifyImportedUser(userId, roadmap.getId(), roadmap.getName(), permission, role);

                successCount++;
            } catch (Exception e) {
                log.error("Failed to process row for email {}: {}", row.getEmail(), e.getMessage());
                errors.add(ExcelImportJob.ImportError.builder()
                        .rowIndex(0)
                        .email(row.getEmail())
                        .errorMessage(e.getMessage())
                        .build());
                failureCount++;
            }
        }

        roadMapRepository.save(roadmap);

        job.setSuccessCount(successCount);
        job.setFailureCount(failureCount);
        job.setErrors(errors);

        if (failureCount == 0) {
            job.setStatus(EImportJobStatus.COMPLETED);
        } else if (successCount == 0) {
            job.setStatus(EImportJobStatus.FAILED);
        } else {
            job.setStatus(EImportJobStatus.PARTIAL);
        }
        job.setCompletedAt(LocalDateTime.now());
        importJobRepository.save(job);
    }

    @Override
    public ExcelImportJobResponse getJobStatus(String jobId, String requestedBy) {
        ExcelImportJob job = importJobRepository.findByIdAndRequestedBy(jobId, requestedBy)
                .orElseThrow(() -> new AppException(ErrorCode.ASSIGNMENT_NOT_FOUND));
        return toJobResponse(job);
    }

    @Override
    public List<ExcelImportJobResponse> getJobsByRoadmap(String roadmapId) {
        Page<ExcelImportJob> jobs = importJobRepository
                .findAllByRoadmapIdOrderByCreatedAtDesc(roadmapId, PageRequest.of(0, 20));
        return jobs.stream()
                .map(this::toJobResponse)
                .collect(Collectors.toList());
    }

    private void notifyImportedUser(String userId, String roadmapId, String roadmapName,
                                   ERoadMapPermission permission, ERole role) {
        try {
            notificationStreamPublisher.publish(
                    NotificationEventMessage.builder()
                            .templateKey("ROADMAP_PERMISSION_IMPORTED")
                            .originService("roadmap-service")
                            .receiverUserId(userId)
                            .referenceType("ROADMAP")
                            .referenceId(roadmapId)
                            .metadata(Map.of(
                                    "roadmapName", roadmapName,
                                    "permission", permission != null ? permission.name() : "VIEW",
                                    "role", role != null ? role.name() : "MEMBER"
                            ))
                            .build());
        } catch (Exception e) {
            log.warn("Failed to send notification to user {}: {}", userId, e.getMessage());
        }
    }

    private ExcelImportJobResponse toJobResponse(ExcelImportJob job) {
        return ExcelImportJobResponse.builder()
                .jobId(job.getId())
                .status(job.getStatus())
                .totalRows(job.getTotalRows())
                .successCount(job.getSuccessCount())
                .failureCount(job.getFailureCount())
                .errors(job.getErrors().stream()
                        .map(e -> ExcelImportJobResponse.ErrorDetail.builder()
                                .rowIndex(e.getRowIndex())
                                .email(e.getEmail())
                                .errorMessage(e.getErrorMessage())
                                .build())
                        .collect(Collectors.toList()))
                .createdAt(job.getCreatedAt())
                .completedAt(job.getCompletedAt())
                .build();
    }
}
