package com.techmap.roadmap.entity;

import java.time.Instant;
import java.util.Map;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

@Data
@Document("ResourceStudyState")
@CompoundIndex(name = "resource_study_scope", def = "{'userId':1,'allocationId':1,'roadmapId':1,'nodeId':1,'resourceId':1,'contentRevision':1}", unique = true)
public class ResourceStudyState {
    @Id private String id;
    private String userId;
    private String allocationId;
    private String roadmapId;
    private String nodeId;
    private String resourceId;
    private String contentRevision;
    private Instant openedAt;
    private Instant completedAt;
    private Instant reachedEndAt;
    private String lastReadPosition;
    private Instant lastPositionAt;
    private String completionEvidenceType;
    private long activeStudyMillis;
    private long maxWatchedMillis;
    private Integer pdfPageCount;
    private Map<String, PdfPageProgress> pdfPages;
    private Map<String, Long> contentBlockMillis;
    private Map<String, ContentSessionCheckpoint> contentSessionCheckpoints;
    private long contentProgressRevision;
    private Integer contentBlockCount;
    private Long contentTotalWeightMillis;
    private Integer contentBlockIndex;
    private Double contentBlockOffset;
    private Double contentScrollOffset;

    public record PdfPageProgress(int viewedZones, int qualifiedMillis) {}
    public record ContentSessionCheckpoint(long sequence, String eventId, Instant acceptedAt,
                                          Instant activeStartAt, Instant activeEndAt, long activeMillis,
                                          Map<String, Long> blockMillis, boolean closed) {}
}
