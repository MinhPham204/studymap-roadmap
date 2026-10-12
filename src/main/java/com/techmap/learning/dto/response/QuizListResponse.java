package com.techmap.learning.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;

/**
 * DTO for paginated quiz list view.
 * Contains a list of quiz summaries and pagination metadata.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class QuizListResponse {

  List<QuizDetailResponse> data;
  int currentPage;
  int totalPages;
  long totalElements;
  int pageSize;
  boolean hasNext;
  boolean hasPrevious;
}


