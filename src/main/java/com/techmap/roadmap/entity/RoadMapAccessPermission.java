package com.techmap.roadmap.entity;

import com.techmap.shared.enums.ERole;
import com.techmap.roadmap.enums.ERoadMapPermission;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.springframework.data.mongodb.core.mapping.Document;

@Builder
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "RoadMap")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadMapAccessPermission {
    String userId;
    @Builder.Default
    ERoadMapPermission permission = ERoadMapPermission.VIEW;
    ERole role; // nullable - null means both roles
}
