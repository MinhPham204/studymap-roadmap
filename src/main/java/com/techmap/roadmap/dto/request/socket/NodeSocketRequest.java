package com.techmap.roadmap.dto.request.socket;

import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.enums.ENodeType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class NodeSocketRequest {
    String roadmapId;
    String nodeId;
    @NotBlank(message = "Node label cannot be blank")
    @Size(max = 100, message = "Node label cannot exceed 100 characters")
    String label;

    @NotBlank(message = "Node content cannot be blank")
    @Size(max = 1000, message = "Node content cannot exceed 1000 characters")
    String content;
    ENodeType nodeType;
    List<ResourceNode> resources;
    @NotNull(message = "Node style cannot be null")
    Map<
            @NotBlank(message = "Style key cannot be blank") String,
            @NotBlank(message = "Style value cannot be blank") Object
            > style;
    ENodeStatus status;
}
