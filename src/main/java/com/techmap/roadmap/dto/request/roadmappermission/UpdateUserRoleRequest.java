package com.techmap.roadmap.dto.request.roadmappermission;

import com.techmap.shared.enums.ERole;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class UpdateUserRoleRequest {
  @NotNull(message = "Role cannot be null")
  ERole role;
}
