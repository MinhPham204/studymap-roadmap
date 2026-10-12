package com.techmap.roadmap.dto.request.roadmap;

import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CreateRoadMapRequest {
    @NotNull(message = "Name must be not null")
    @Size(min = 3, max = 100, message = "Please enter a roadmap name (minimum 3 characters, maximum 100 characters).")
    String name;
    @NotNull(message = "Description must be not null")
    @Size(min = 3, max = 1000, message = "Please enter a roadmap description (minimum 3 characters, maximum 1000 characters).")
    String description;

    String roadmapCategoryId;

    @Builder.Default
    List<String> teacherIds = new ArrayList<>();

    @Builder.Default
    List<String> studentIds = new ArrayList<>();
}
