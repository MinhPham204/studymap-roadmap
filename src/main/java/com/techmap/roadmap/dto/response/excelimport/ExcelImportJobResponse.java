package com.techmap.roadmap.dto.response.excelimport;

import com.techmap.roadmap.enums.EImportJobStatus;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ExcelImportJobResponse {
    String jobId;
    EImportJobStatus status;
    int totalRows;
    int successCount;
    int failureCount;
    List<ErrorDetail> errors;
    LocalDateTime createdAt;
    LocalDateTime completedAt;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ErrorDetail {
        int rowIndex;
        String email;
        String errorMessage;
    }
}
