package com.techmap.roadmap.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

@Service
@Slf4j
@RequiredArgsConstructor
public class StorageRestClient {

    private final RestTemplate storageRestTemplate;

    /**
     * Calls DELETE /file/{fileId} on storage-service to remove the file and update
     * the RoadmapStorage quota. Failures are logged at WARN level and never thrown
     * so that a storage-service outage does not block roadmap resource removal.
     */
    public void deleteFile(String fileId) {
        try {
            storageRestTemplate.delete("/file/internal/{fileId}", fileId);
            log.info("Deleted file {} from storage-service", fileId);
        } catch (Exception ex) {
            log.warn("Failed to delete file {} from storage-service: {}", fileId, ex.getMessage());
        }
    }
}
