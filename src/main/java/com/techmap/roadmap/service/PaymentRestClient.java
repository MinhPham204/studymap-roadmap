package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
@RequiredArgsConstructor
public class PaymentRestClient {

    private final RestTemplate paymentRestTemplate;

    public PlanLimitsResponse getPlanLimits() {
        String token = AuthenticationUtil.getRawTokenString();
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        HttpEntity<Void> entity = new HttpEntity<>(headers);

        ResponseEntity<Map<String, Object>> response = paymentRestTemplate.exchange(
                "/api/v1/subscriptions/current/plan-limits",
                HttpMethod.GET,
                entity,
                new ParameterizedTypeReference<>() {});

        Map<String, Object> body = response.getBody();
        if (body == null) {
            throw new IllegalStateException("Empty response from payment-service plan-limits endpoint");
        }
        Object result = body.get("data");
        if (!(result instanceof Map<?, ?> resultMap)) {
            throw new IllegalStateException("Unexpected response format from payment-service plan-limits endpoint");
        }
        int maxRoadmaps = ((Number) resultMap.get("maxRoadmaps")).intValue();
        long maxStoragePerRoadmap = resultMap.get("maxStoragePerRoadmap") instanceof Number n
                ? n.longValue() : 0L;
        return new PlanLimitsResponse(maxRoadmaps, maxStoragePerRoadmap);
    }
}
