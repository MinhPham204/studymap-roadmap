package com.techmap.roadmap.dto.response.roadmappermission;

import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.shared.enums.ERole;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RolePermissionResponse {
  String userId;
  ERoadMapPermission permission;
  ERole role;
}
