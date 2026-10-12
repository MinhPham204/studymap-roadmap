package com.techmap.roadmap.dto.request.roadmap;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class EdgeRequest {

    String edgeId;
    @NotBlank(message = "Edge source cannot be blank")
    @Size(max = 100, message = "Edge source cannot exceed 100 characters")
    String source;

    @NotBlank(message = "Edge target cannot be blank")
    @Size(max = 100, message = "Edge target cannot exceed 100 characters")
    String target;
    @NotNull(message = "Edge style cannot be null")
    Map<
            @NotBlank(message = "Style key cannot be blank") String,
            @NotBlank(message = "Style value cannot be blank") Object
            > style;
}
