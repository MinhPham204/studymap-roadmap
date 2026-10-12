package com.techmap.roadmap.dto.request.roadmappermission;

import com.techmap.roadmap.enums.ERoadMapPermission;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AddTeacherRequest {
  @NotBlank(message = "UserId cannot be blank")
  @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$", message = "UserId must be a valid UUID (xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx)")
  String userId;

  @Builder.Default
  ERoadMapPermission permission = ERoadMapPermission.VIEW;
}
