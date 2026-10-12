package com.techmap.roadmap.dto.request.roadmap;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AINodeImportRequest {
  @NotBlank(message = "Node id cannot be blank")
  String nodeId;

  String content;

  @NotBlank(message = "Node label cannot be blank")
  String label;

  String trackingStatus;

  String nodeType;

  @NotNull(message = "Node style cannot be null")
  Map<String, Object> style;
}
