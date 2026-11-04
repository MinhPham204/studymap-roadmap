package com.techmap.roadmap.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

@Service
public class PaymentRestClient {
    private final RestTemplate paymentRestTemplate;

    public PaymentRestClient(RestTemplate paymentRestTemplate) {
        this.paymentRestTemplate = paymentRestTemplate;
    }

    public PlanLimitsResponse getPlanLimits() {
        try {
            var headers = new HttpHeaders();
            headers.set(HttpHeaders.AUTHORIZATION, AuthenticationUtil.getRawTokenString());
            var response = paymentRestTemplate.exchange(
                    "/api/v1/subscriptions/current/plan-limits",
                    HttpMethod.GET,
                    new HttpEntity<Void>(headers),
                    JsonNode.class);

            JsonNode envelope = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful()
                    || envelope == null
                    || !isInteger(envelope.get("code"))
                    || envelope.get("code").intValue() != 1000) {
                throw new IllegalArgumentException("Invalid payment plan limits response");
            }

            JsonNode limits = envelope.get("result");
            if (limits == null || !limits.isObject()
                    || !isInteger(limits.get("maxRoadmaps"))
                    || !isInteger(limits.get("storageGb"))) {
                throw new IllegalArgumentException("Invalid payment plan limits payload");
            }

            int maxRoadmaps = limits.get("maxRoadmaps").intValue();
            int storageGb = limits.get("storageGb").intValue();
            if (maxRoadmaps < -1 || storageGb <= 0) {
                throw new IllegalArgumentException("Invalid payment plan limits values");
            }
            return new PlanLimitsResponse(maxRoadmaps, storageGb);
        } catch (RuntimeException failure) {
            // Fail closed and avoid leaking upstream response details.
            throw new AppException(ErrorCode.PAYMENT_PLAN_LIMITS_UNAVAILABLE);
        }
    }

    private static boolean isInteger(JsonNode value) {
        return value != null && value.isIntegralNumber() && value.canConvertToInt();
    }
}
