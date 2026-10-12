package com.techmap.roadmap.dto.request.roadmappermission;

import com.techmap.roadmap.enums.ERoadMapPermission;
import jakarta.validation.constraints.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class UpdateRoadmapPermissionRequest {
    /**
     * ID của user theo dạng UUID: 72bdc8c5-a76d-4f5c-ab9a-5d099a5e70b7
     */
    @NotBlank(message = "UserId cannot be blank")
    @Pattern(
            regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
            message = "UserId must be a valid UUID (xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx)"
    )
    String userId;
    ERoadMapPermission permission;
}
