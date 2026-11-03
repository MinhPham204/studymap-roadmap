package com.techmap.roadmap.dto.request.roadmap;

import com.techmap.roadmap.enums.ENodeStatus;
import lombok.Data;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Data
public class NodeTrackingUpdateRequest {
    @NotBlank
    private String nodeId;
    @NotNull
    private ENodeStatus status;
    private String allocationId;
}
