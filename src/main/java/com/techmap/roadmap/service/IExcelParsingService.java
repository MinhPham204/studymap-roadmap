package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.request.excelimport.ParsedExcelResult;
import org.springframework.web.multipart.MultipartFile;

public interface IExcelParsingService {
    ParsedExcelResult parseExcelFile(MultipartFile file);
}
