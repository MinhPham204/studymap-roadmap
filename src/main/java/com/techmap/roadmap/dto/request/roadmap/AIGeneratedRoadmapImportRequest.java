package com.techmap.roadmap.dto.request.roadmap;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AIGeneratedRoadmapImportRequest {
  @NotBlank(message = "Name cannot be blank")
  String name;

  @NotBlank(message = "Description cannot be blank")
  String description;

  String roadmapCategoryId;

  @NotNull(message = "Nodes cannot be null")
  @NotEmpty(message = "Nodes cannot be empty")
  @Valid
  List<AINodeImportRequest> nodes;

  @NotNull(message = "Edges cannot be null")
  @Valid
  List<AIEdgeImportRequest> edges;

  @Builder.Default
  List<String> teacherIds = new ArrayList<>();

  @Builder.Default
  List<String> studentIds = new ArrayList<>();
}
