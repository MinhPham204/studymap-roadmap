package com.techmap.learning.dto.request;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

/**
 * Parameters for filtering quiz list queries.
 * Used with getMyQuizzes endpoint.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class QuizFilterParams {

  /**
   * Filter by roadmap ID.
   */
  String roadmapId;

  /**
   * Filter by visibility status.
   */
  Boolean visible;

  /**
   * Filter by node ID.
   */
  String nodeId;

  /**
   * Search by quiz title (case-insensitive partial match).
   */
  String search;
}


