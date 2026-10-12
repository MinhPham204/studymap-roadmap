package com.techmap.roadmap.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

@Configuration
public class StorageRestClientConfig {

    private static final String INTERNAL_API_KEY_HEADER = "X-Internal-Api-Key";

    @Bean
    public RestTemplate storageRestTemplate(RestTemplateBuilder builder,
            @Value("${app.storage-service.base-url}") String baseUrl,
            @Value("${app.storage-service.internal-api-key}") String internalApiKey) {
        return builder
                .rootUri(baseUrl)
                .connectTimeout(Duration.ofSeconds(5))
                .readTimeout(Duration.ofSeconds(10))
                .interceptors((request, body, execution) -> {
                    request.getHeaders().set(INTERNAL_API_KEY_HEADER, internalApiKey);
                    return execution.execute(request, body);
                })
                .build();
    }
}
