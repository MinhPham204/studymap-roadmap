package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

@Service
@RequiredArgsConstructor
public class PaymentRestClient {
    private final RestTemplate paymentRestTemplate;
    public record LimitsEnvelope(Integer code, LimitsPayload data) {
        @com.fasterxml.jackson.annotation.JsonCreator(mode = com.fasterxml.jackson.annotation.JsonCreator.Mode.DELEGATING)
        public static LimitsEnvelope read(com.fasterxml.jackson.databind.JsonNode root) {
            if (root == null || !root.isObject() || !integer(root.get("code"), true))
                throw new IllegalArgumentException("Invalid plan limits envelope");
            var data = root.get("data");
            if (data == null || !data.isObject() || !integer(data.get("maxRoadmaps"), true)
                    || !integer(data.get("maxStoragePerRoadmap"), false))
                throw new IllegalArgumentException("Invalid plan limits payload");
            return new LimitsEnvelope(root.get("code").intValue(), new LimitsPayload(
                    data.get("maxRoadmaps").intValue(), data.get("maxStoragePerRoadmap").longValue()));
        }
        private static boolean integer(com.fasterxml.jackson.databind.JsonNode value, boolean int32) {
            return value != null && value.isIntegralNumber() && (int32 ? value.canConvertToInt() : value.canConvertToLong());
        }
    }
    public record LimitsPayload(Integer maxRoadmaps, Long maxStoragePerRoadmap) {}

    public PlanLimitsResponse getPlanLimits() {
        String token = AuthenticationUtil.getRawTokenString();
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, token);
        try {
            var response = paymentRestTemplate.exchange("/api/v1/subscriptions/current/plan-limits",
                    HttpMethod.GET, new HttpEntity<Void>(headers), LimitsEnvelope.class);
            if (!response.getStatusCode().is2xxSuccessful()) throw new IllegalArgumentException("Payment returned non-success status");
            var body = response.getBody();
            if (body == null || !Integer.valueOf(1000).equals(body.code()) || body.data() == null)
                throw new IllegalArgumentException("Invalid plan limits envelope");
            var limits = body.data();
            if (limits.maxRoadmaps() == null || limits.maxRoadmaps() < -1
                    || limits.maxStoragePerRoadmap() == null || limits.maxStoragePerRoadmap() <= 0)
                throw new IllegalArgumentException("Invalid plan limits payload");
            return new PlanLimitsResponse(limits.maxRoadmaps(), limits.maxStoragePerRoadmap());
        } catch (RuntimeException failure) {
            // Keep quota enforced and hide upstream bodies (which may contain private provider details).
            throw new AppException(ErrorCode.PAYMENT_PLAN_LIMITS_UNAVAILABLE);
        }
    }
}
