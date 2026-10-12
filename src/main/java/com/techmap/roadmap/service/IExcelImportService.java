package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.response.excelimport.ExcelImportJobResponse;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface IExcelImportService {
    ExcelImportJobResponse createImportJob(String roadmapId, String requestedBy, MultipartFile file);

    ExcelImportJobResponse getJobStatus(String jobId, String requestedBy);

    List<ExcelImportJobResponse> getJobsByRoadmap(String roadmapId);
}
