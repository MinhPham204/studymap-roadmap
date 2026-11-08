package com.techmap.roadmap.dto.request.roadmapcategory;

import jakarta.validation.constraints.NotBlank;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CreateRoadmapCategoryRequest {
    @NotBlank(message = "Roadmap category name cannot be blank")
    String name;

    @NotBlank(message = "Roadmap category description cannot be blank")
    String description;

    @NotBlank(message = "Roadmap category group is required")
    String groupId;
}
