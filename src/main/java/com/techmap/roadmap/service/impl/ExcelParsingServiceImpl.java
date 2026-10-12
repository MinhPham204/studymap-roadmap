package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.request.excelimport.*;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.service.IExcelParsingService;
import com.techmap.shared.enums.ERole;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

@Slf4j
@Service
public class ExcelParsingServiceImpl implements IExcelParsingService {

    private static final long MAX_FILE_SIZE = 5 * 1024 * 1024; // 5MB
    private static final int MAX_ROWS = 500;
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    @Override
    public ParsedExcelResult parseExcelFile(MultipartFile file) {
        List<ImportRowData> rows = new ArrayList<>();
        List<ExcelImportError> errors = new ArrayList<>();

        validateFileFormat(file);
        validateFileSize(file);

        try (Workbook workbook = createWorkbook(file)) {
            Sheet sheet = workbook.getSheetAt(0);
            validateHeaders(sheet);

            Map<String, Integer> headerMap = buildHeaderMap(sheet.getRow(0));
            int emailCol = headerMap.get("email");
            int permissionCol = headerMap.getOrDefault("permission", -1);
            int roleCol = headerMap.getOrDefault("role", -1);

            int nonEmptyRowCount = 0;
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row != null && !isEmptyRow(row)) {
                    nonEmptyRowCount++;
                }
            }

            if (nonEmptyRowCount > MAX_ROWS) {
                log.warn("Excel file has {} non-empty rows, exceeds limit of {}", nonEmptyRowCount, MAX_ROWS);
                throw new IllegalArgumentException("File exceeds maximum of 500 rows");
            }
            log.info("Excel file validation passed: {} non-empty data rows", nonEmptyRowCount);

            Set<String> seenEmails = new HashSet<>();
            int rowIndex = 2; // 1-based, accounting for header row

            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row == null || isEmptyRow(row)) {
                    continue;
                }

                String email = getCellValueAsString(row.getCell(emailCol)).trim();
                String permissionStr = permissionCol >= 0 ? getCellValueAsString(row.getCell(permissionCol)).trim() : "";
                String roleStr = roleCol >= 0 ? getCellValueAsString(row.getCell(roleCol)).trim() : "";

                int currentRowIndex = rowIndex++;
                ExcelImportError rowError = validateRow(email, permissionStr, roleStr, seenEmails, currentRowIndex);

                if (rowError != null) {
                    errors.add(rowError);
                } else {
                    ERoadMapPermission permission = parsePermission(permissionStr);
                    ERole role = parseRole(roleStr);

                    rows.add(ImportRowData.builder()
                            .email(email.toLowerCase())
                            .permission(permission)
                            .role(role)
                            .build());

                    seenEmails.add(email.toLowerCase());
                }
            }

            log.info("Excel file parsed successfully: {} valid rows, {} errors", rows.size(), errors.size());

        } catch (IOException e) {
            log.error("Failed to parse Excel file", e);
            throw new IllegalArgumentException("Failed to parse Excel file: " + e.getMessage());
        }

        return ParsedExcelResult.builder()
                .rows(rows)
                .errors(errors)
                .build();
    }

    private void validateFileFormat(MultipartFile file) {
        String filename = file.getOriginalFilename();
        if (filename == null ||
                (!filename.endsWith(".xlsx") && !filename.endsWith(".xls"))) {
            throw new IllegalArgumentException("Only .xlsx and .xls files are accepted");
        }
    }

    private void validateFileSize(MultipartFile file) {
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("File size exceeds maximum of 5MB");
        }
    }

    private Workbook createWorkbook(MultipartFile file) throws IOException {
        String filename = file.getOriginalFilename();
        if (filename != null && filename.endsWith(".xlsx")) {
            return new XSSFWorkbook(file.getInputStream());
        } else {
            return new HSSFWorkbook(file.getInputStream());
        }
    }

    private void validateHeaders(Sheet sheet) {
        Row headerRow = sheet.getRow(0);
        if (headerRow == null) {
            throw new IllegalArgumentException("Excel file must have a header row");
        }

        boolean hasEmail = false;
        for (int i = 0; i < headerRow.getLastCellNum(); i++) {
            Cell cell = headerRow.getCell(i);
            String header = getCellValueAsString(cell).toLowerCase().trim();
            if ("email".equals(header)) {
                hasEmail = true;
                break;
            }
        }

        if (!hasEmail) {
            throw new IllegalArgumentException("Required column 'Email' not found");
        }
    }

    private Map<String, Integer> buildHeaderMap(Row headerRow) {
        Map<String, Integer> map = new HashMap<>();
        for (int i = 0; i < headerRow.getLastCellNum(); i++) {
            String header = getCellValueAsString(headerRow.getCell(i)).toLowerCase().trim();
            map.put(header, i);
        }
        return map;
    }

    private boolean isEmptyRow(Row row) {
        for (int i = 0; i < row.getLastCellNum(); i++) {
            Cell cell = row.getCell(i);
            if (cell != null && cell.getCellType() != CellType.BLANK) {
                String value = getCellValueAsString(cell).trim();
                if (!value.isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }

    private ExcelImportError validateRow(String email, String permission, String role,
                                         Set<String> seenEmails, int rowIndex) {
        if (email.isEmpty()) {
            return ExcelImportError.builder()
                    .rowIndex(rowIndex)
                    .email("")
                    .errorMessage("Email is required")
                    .build();
        }

        if (!EMAIL_PATTERN.matcher(email).matches()) {
            return ExcelImportError.builder()
                    .rowIndex(rowIndex)
                    .email(email)
                    .errorMessage("Invalid email format")
                    .build();
        }

        String lowerEmail = email.toLowerCase();
        if (seenEmails.contains(lowerEmail)) {
            return ExcelImportError.builder()
                    .rowIndex(rowIndex)
                    .email(email)
                    .errorMessage("Duplicate email in file")
                    .build();
        }

        if (!permission.isEmpty() && !permission.equalsIgnoreCase("VIEW") && !permission.equalsIgnoreCase("EDIT")) {
            return ExcelImportError.builder()
                    .rowIndex(rowIndex)
                    .email(email)
                    .errorMessage("Permission must be VIEW or EDIT")
                    .build();
        }

        if (!role.isEmpty() && !role.equalsIgnoreCase("TEACHER") && !role.equalsIgnoreCase("STUDENT")) {
            return ExcelImportError.builder()
                    .rowIndex(rowIndex)
                    .email(email)
                    .errorMessage("Role must be TEACHER or STUDENT")
                    .build();
        }

        return null;
    }

    private ERoadMapPermission parsePermission(String permission) {
        if (permission == null || permission.isEmpty()) {
            return ERoadMapPermission.VIEW;
        }
        return ERoadMapPermission.valueOf(permission.toUpperCase());
    }

    private ERole parseRole(String role) {
        if (role == null || role.isEmpty()) {
            return null;
        }
        return ERole.valueOf(role.toUpperCase());
    }

    private String getCellValueAsString(Cell cell) {
        if (cell == null) {
            return "";
        }
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> String.valueOf((long) cell.getNumericCellValue());
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case FORMULA -> cell.getCellFormula();
            default -> "";
        };
    }
}
