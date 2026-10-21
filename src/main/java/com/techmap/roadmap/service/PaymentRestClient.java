package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

@Slf4j
@Service
public class PaymentRestClient {

    private final RestTemplate paymentRestTemplate;
    private final Map<String, Integer> roadmapLimits;

    public PaymentRestClient(RestTemplate paymentRestTemplate,
            @Value("${app.roadmap-limits.free:5}") int free,
            @Value("${app.roadmap-limits.pro:50}") int pro,
            @Value("${app.roadmap-limits.enterprise:-1}") int enterprise) {
        if (free < -1 || pro < -1 || enterprise < -1) {
            throw new IllegalArgumentException("Roadmap limits must be -1 (unlimited) or nonnegative");
        }
        this.paymentRestTemplate = paymentRestTemplate;
        this.roadmapLimits = Map.of("FREE", free, "PRO", pro, "ENTERPRISE", enterprise);
    }

    public PlanLimitsResponse getPlanLimits() {
        String token = AuthenticationUtil.getRawTokenString();
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        HttpEntity<Void> entity = new HttpEntity<>(headers);

        ResponseEntity<Map<String, Object>> response = paymentRestTemplate.exchange(
                "/api/v1/subscriptions/current",
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<>() {});

        Map<String, Object> body = response.getBody();
        if (body == null) {
            throw new IllegalStateException("Empty response from payment-service current subscription endpoint");
        }
        Object result = body.get("data");
        if (!(result instanceof Map<?, ?> resultMap)) {
            throw new IllegalStateException("Unexpected response format from payment-service current subscription endpoint");
        }
        Object planType = resultMap.get("planType");
        Integer maxRoadmaps = planType instanceof String name ? roadmapLimits.get(name) : null;
        if (maxRoadmaps == null) {
            throw new IllegalStateException("Missing or unsupported subscription plan type");
        }
        // This client enforces roadmap count only; storage quotas are handled separately.
        return new PlanLimitsResponse(maxRoadmaps, 0L);
    }
}
