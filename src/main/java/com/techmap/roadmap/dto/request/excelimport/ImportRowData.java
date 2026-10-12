package com.techmap.roadmap.dto.request.excelimport;

import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.shared.enums.ERole;
import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ImportRowData {
    String email;
    ERoadMapPermission permission;
    ERole role;
}
