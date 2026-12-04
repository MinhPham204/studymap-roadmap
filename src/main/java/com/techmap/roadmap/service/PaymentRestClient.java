package com.techmap.roadmap.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.beans.factory.annotation.Value;

@Service
@Slf4j
public class PaymentRestClient {
    private final RestTemplate paymentRestTemplate;
    private final String internalApiKey;

    @Autowired
    public PaymentRestClient(RestTemplate paymentRestTemplate,
                             @Value("${app.payment-service.internal-api-key:}") String internalApiKey) {
        this.paymentRestTemplate = paymentRestTemplate;
        this.internalApiKey = internalApiKey;
    }

    public PaymentRestClient(RestTemplate paymentRestTemplate) { this(paymentRestTemplate, ""); }

    public void reserveRoadmapCreation(String userId, String periodId, String operationId) {
        mutateUsage(userId, periodId, operationId, "reserve");
    }

    public void commitRoadmapCreation(String userId, String periodId, String operationId) {
        mutateUsage(userId, periodId, operationId, "commit");
    }

    public void releaseRoadmapCreation(String userId, String periodId, String operationId) {
        mutateUsage(userId, periodId, operationId, "release");
    }

    /** One debit per successfully AI-graded answer; referenceId is stable across retries. */
    public void consumeQuizAiGrading(String userId, long amount, String referenceId) {
        var headers = new HttpHeaders();
        headers.set("X-Internal-Api-Key", internalApiKey);
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        var body = java.util.Map.of("userId", userId, "featureType", "QUIZ", "amount", amount,
                "referenceId", referenceId, "description", "AI grading for quiz short answer");
        try {
            var response = paymentRestTemplate.exchange("/api/v1/internal/credits/consume", HttpMethod.POST,
                    new HttpEntity<>(body, headers), JsonNode.class);
            JsonNode envelope = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || envelope == null || !isInteger(envelope.get("code"))
                    || envelope.get("code").intValue() != 1000) {
                throw new IllegalStateException("Quiz grading credit could not be consumed");
            }
        } catch (RestClientResponseException failure) {
            throw new IllegalStateException("Quiz grading credit could not be consumed", failure);
        }
    }

    /** Checks current available credits before spending money on AI grading; this is not a reservation. */
    public boolean hasCreditsForQuizAiGrading(String userId, long requiredAmount) {
        if (requiredAmount < 0) throw new IllegalArgumentException("requiredAmount must not be negative");
        var headers = new HttpHeaders();
        headers.set("X-Internal-Api-Key", internalApiKey);
        try {
            var response = paymentRestTemplate.exchange("/api/v1/internal/credits/balance?userId={userId}",
                    HttpMethod.GET, new HttpEntity<Void>(headers), JsonNode.class, userId);
            JsonNode envelope = response.getBody();
            JsonNode data = envelope == null ? null : envelope.get("data");
            JsonNode balance = data == null ? null : data.get("balance");
            if (!response.getStatusCode().is2xxSuccessful() || envelope == null || !isInteger(envelope.get("code"))
                    || envelope.get("code").intValue() != 1000 || !isLong(balance) || balance.longValue() < 0) {
                throw new IllegalStateException("Invalid payment credit balance response");
            }
            return balance.longValue() >= requiredAmount;
        } catch (RestClientResponseException failure) {
            throw new IllegalStateException("Quiz grading credit balance is unavailable", failure);
        }
    }

    private void mutateUsage(String userId, String periodId, String operationId, String action) {
        var headers = new HttpHeaders();
        headers.set("X-Internal-Api-Key", internalApiKey);
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        var body = java.util.Map.of("userId", userId, "resource", "ROADMAP", "operationId", operationId, "amount", 1);
        try {
            var response = paymentRestTemplate.exchange("/api/v1/internal/subscriptions/periods/{periodId}/usage/{action}",
                    HttpMethod.POST, new HttpEntity<>(body, headers), JsonNode.class, periodId, action);
            JsonNode envelope = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || envelope == null || !isInteger(envelope.get("code"))
                    || envelope.get("code").intValue() != 1000) {
                throw new IllegalStateException("Could not update roadmap quota usage");
            }
        } catch (HttpClientErrorException paymentError) {
            if (paymentError.getStatusCode().value() == 402) throw new AppException(ErrorCode.ROADMAP_LIMIT_EXCEEDED);
            throw new AppException(ErrorCode.PAYMENT_PLAN_LIMITS_UNAVAILABLE);
        }
    }

    public PlanLimitsResponse getPlanLimits() {
        try {
            var headers = new HttpHeaders();
            headers.set("X-Internal-Api-Key", internalApiKey);
            var response = paymentRestTemplate.exchange(
                    "/api/v1/internal/subscriptions/plan-limits-for-user?userId={userId}",
                    HttpMethod.GET,
                    new HttpEntity<Void>(headers),
                    JsonNode.class,
                    AuthenticationUtil.getUserIdFromToken());

            JsonNode envelope = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful()
                    || envelope == null
                    || !isInteger(envelope.get("code"))
                    || envelope.get("code").intValue() != 1000) {
                throw new IllegalArgumentException("Invalid payment plan limits response");
            }

            // payment-service ApiResponse serializes its payload as `data` (not `result`).
            JsonNode limits = envelope.get("data");
            if (limits == null || !limits.isObject()
                    || !isInteger(limits.get("maxRoadmaps"))
                    || (!isInteger(limits.get("storageGb")) && !isLong(limits.get("uploadBytesPerPeriod")))) {
                throw new IllegalArgumentException("Invalid payment plan limits payload");
            }

            int maxRoadmaps = limits.get("maxRoadmaps").intValue();
            long uploadBytes = isLong(limits.get("uploadBytesPerPeriod"))
                    ? limits.get("uploadBytesPerPeriod").longValue()
                    : Math.multiplyExact((long) limits.get("storageGb").intValue(), 1_073_741_824L);
            int storageGb = Math.toIntExact((uploadBytes + 1_073_741_823L) / 1_073_741_824L);
            if (maxRoadmaps < -1 || uploadBytes < 0) {
                throw new IllegalArgumentException("Invalid payment plan limits values");
            }
            String periodId = limits.hasNonNull("periodId") ? limits.get("periodId").asText() : null;
            return new PlanLimitsResponse(maxRoadmaps, storageGb, periodId, uploadBytes);
        } catch (RuntimeException failure) {
            String reason = failure instanceof RestClientResponseException responseFailure
                    ? "HTTP " + responseFailure.getStatusCode().value()
                    : failure instanceof IllegalArgumentException invalidResponse
                            ? invalidResponse.getMessage()
                            : failure.getClass().getSimpleName();
            log.warn("Could not retrieve plan limits from payment-service: {}", reason);
            // Fail closed and avoid leaking upstream response details.
            throw new AppException(ErrorCode.PAYMENT_PLAN_LIMITS_UNAVAILABLE);
        }
    }

    private static boolean isInteger(JsonNode value) {
        return value != null && value.isIntegralNumber() && value.canConvertToInt();
    }

    private static boolean isLong(JsonNode value) {
        return value != null && value.isIntegralNumber() && value.canConvertToLong();
    }
}
