package com.techmap.roadmap.dto.request.socket;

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
public class EdgeSocketRequest {
    @NotBlank(message = "Roadmap id cannot be blank")
    String roadmapId;
    @NotBlank(message = "EdgeId cannot be blank")
    String edgeId;
    @NotBlank(message = "Edge source cannot be blank")
    String source;

    @NotBlank(message = "Edge target cannot be blank")
    String target;
    @NotNull(message = "Node style cannot be null")
    Map<
            @NotBlank(message = "Style key cannot be blank") String,
            @NotBlank(message = "Style value cannot be blank") Object
            > style;
}
