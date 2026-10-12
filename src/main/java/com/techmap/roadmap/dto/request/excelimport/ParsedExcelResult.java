package com.techmap.roadmap.dto.request.excelimport;

import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ParsedExcelResult {
    java.util.List<ImportRowData> rows;
    java.util.List<ExcelImportError> errors;
}
