package com.techmap.roadmap.dto.response.roadmap;

import com.techmap.roadmap.dto.request.roadmap.EdgeRequest;
import com.techmap.roadmap.dto.request.roadmap.NodeRequest;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import com.techmap.roadmap.enums.ECreationSource;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CreateRoadMapResponse {
    String id;
    String name;
    String description;
    ECreationSource creationSource;
}
