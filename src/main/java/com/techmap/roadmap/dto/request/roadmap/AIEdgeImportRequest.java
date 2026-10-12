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
public class AIEdgeImportRequest {
  @NotBlank(message = "Edge id cannot be blank")
  String edgeId;

  @NotBlank(message = "Edge source cannot be blank")
  String source;

  @NotBlank(message = "Edge target cannot be blank")
  String target;

  @NotNull(message = "Edge style cannot be null")
  Map<String, Object> style;
}
