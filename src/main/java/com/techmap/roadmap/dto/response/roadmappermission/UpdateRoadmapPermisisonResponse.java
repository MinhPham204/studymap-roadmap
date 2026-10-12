package com.techmap.roadmap.dto.response.roadmappermission;

import com.techmap.roadmap.enums.ERoadMapPermission;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class UpdateRoadmapPermisisonResponse {
    String userId;
    ERoadMapPermission permission;
}
