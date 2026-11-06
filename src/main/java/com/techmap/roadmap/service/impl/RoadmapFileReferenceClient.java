package com.techmap.roadmap.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.List;

@Component
public class RoadmapFileReferenceClient {
    private final RestTemplate rest = new RestTemplate();
    private final String baseUrl;
    private final String apiKey;

    public RoadmapFileReferenceClient(
            @Value("${app.storage-service.base-url}") String baseUrl,
            @Value("${app.storage-service.internal-api-key}") String apiKey) {
        this.baseUrl = baseUrl.replaceAll("/$", "");
        this.apiKey = apiKey;
    }

    public void grant(String sourceRoadmapId, String destinationRoadmapId, String ownerId, List<String> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) return;
        post("grant", new ReferenceRequest(sourceRoadmapId, destinationRoadmapId, ownerId, fileIds));
    }

    public void revoke(String destinationRoadmapId, String ownerId, List<String> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) return;
        post("revoke", new ReferenceRequest(null, destinationRoadmapId, ownerId, fileIds));
    }

    private void post(String action, ReferenceRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Internal-Api-Key", apiKey);
        rest.postForEntity(baseUrl + "/file/internal/references/" + action,
                new HttpEntity<>(request, headers), Void.class);
    }

    private record ReferenceRequest(String sourceRoadmapId, String destinationRoadmapId,
                                    String ownerId, List<String> fileIds) {}
}
