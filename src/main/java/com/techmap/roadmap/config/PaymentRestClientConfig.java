package com.techmap.roadmap.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

@Configuration
public class PaymentRestClientConfig {

    @Bean
    public RestTemplate paymentRestTemplate(RestTemplateBuilder builder,
            @Value("${app.payment-service.base-url}") String baseUrl) {
        return builder
                .rootUri(baseUrl)
                .connectTimeout(Duration.ofSeconds(5))
                .readTimeout(Duration.ofSeconds(10))
                .build();
    }
}
