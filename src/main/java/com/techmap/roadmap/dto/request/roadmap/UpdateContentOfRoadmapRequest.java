package com.techmap.roadmap.dto.request.roadmap;

import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class UpdateContentOfRoadmapRequest {
    @NotNull(message = "Name must cannot be null")
    @NotBlank(message = "Name of roadmap cannot be blank")
    String name;
    @NotNull(message = "Description must cannot be null")
    @NotBlank(message = "Description of roadmap cannot be blank")
    String description;
    @NotNull(message = "Nodes must cannot be null")
    List<Node> nodes;
    @NotNull(message = "Edges must cannot be null")
    List<Edge> edges;
}
