package com.techmap.roadmap.entity;

import com.techmap.roadmap.enums.EImportJobStatus;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "ExcelImportJob")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ExcelImportJob {

    @Id
    String id;

    @Indexed
    @Field("roadmap_id")
    String roadmapId;

    @Indexed
    @Field("requested_by")
    String requestedBy;

    @Field("status")
    @Builder.Default
    EImportJobStatus status = EImportJobStatus.PENDING;

    @Field("total_rows")
    int totalRows;

    @Field("success_count")
    @Builder.Default
    int successCount = 0;

    @Field("failure_count")
    @Builder.Default
    int failureCount = 0;

    @Field("errors")
    @Builder.Default
    List<ImportError> errors = new ArrayList<>();

    @CreatedDate
    @Field("created_at")
    LocalDateTime createdAt;

    @Field("completed_at")
    LocalDateTime completedAt;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ImportError {
        int rowIndex;
        String email;
        String errorMessage;
    }
}
