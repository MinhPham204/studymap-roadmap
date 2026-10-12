package com.techmap.roadmap.dto.request.excelimport;

import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ExcelImportError {
    int rowIndex;
    String email;
    String errorMessage;
}
