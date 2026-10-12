package com.techmap.roadmap.dto.request.roadmap;

import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class UpdateRoadmapScopeRequest {
    @NotNull(message = "Scope cannot be null")
    EAccessStatusRoadmap scope;
}
