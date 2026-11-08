package com.techmap.roadmap.dto.request.roadmapcategory;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class RoadmapCategoryGroupRequest {
    @NotBlank(message = "Roadmap category group name cannot be blank")
    private String name;
}
