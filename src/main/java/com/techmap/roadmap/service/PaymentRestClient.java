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

    public PaymentRestClient(RestTemplate paymentRestTemplate) {
        this.paymentRestTemplate = paymentRestTemplate;
    }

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
            throw new IllegalStateException("Empty response from payment-service current subscription endpoint");
        }
        Object result = body.get("data");
        if (!(result instanceof Map<?, ?> resultMap)) {
            throw new IllegalStateException("Unexpected response format from payment-service current subscription endpoint");
        }
        Object maxRoadmaps = resultMap.get("maxRoadmaps");
        Object storageGb = resultMap.get("storageGb");
        if (!(maxRoadmaps instanceof Number roadmapCount) || !(storageGb instanceof Number storage)) {
            throw new IllegalStateException("Missing resource limits in payment-service plan limits response");
        }
        return new PlanLimitsResponse(roadmapCount.intValue(), storage.intValue());
    }
}
