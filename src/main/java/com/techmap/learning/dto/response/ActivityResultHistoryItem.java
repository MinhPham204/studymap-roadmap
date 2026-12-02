package com.techmap.learning.dto.response;

import java.time.Instant;

/** Safe, compact result row for rendering old and redo rounds together. */
public record ActivityResultHistoryItem(String resultId, String assetType, String assetId,
        String title, String status, String score, String studentId, String studentName,
        Integer round, Instant recordedAt) { }
