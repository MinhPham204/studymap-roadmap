package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class PaymentRestClientTest {
    private MockRestServiceServer server;
    private PaymentRestClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        client = new PaymentRestClient(restTemplate, "test-internal-key");
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none").subject("teacher").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        server.verify();
    }

    @Test
    void readsEffectivePlanLimitsUsingInternalUserLookup() {
        server.expect(requestTo("/api/v1/internal/subscriptions/plan-limits-for-user?userId=teacher"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Internal-Api-Key", "test-internal-key"))
                .andRespond(withSuccess("{\"code\":1000,\"data\":{\"planType\":\"PRO\","
                        + "\"maxRoadmaps\":5,\"storageGb\":20}}", MediaType.APPLICATION_JSON));

        assertThat(client.getPlanLimits()).isEqualTo(new PlanLimitsResponse(5, 20));
    }

    @Test
    void acceptsUnlimitedRoadmapsWithoutConvertingTheLimitToZero() {
        server.expect(requestTo("/api/v1/internal/subscriptions/plan-limits-for-user?userId=teacher"))
                .andRespond(withSuccess("{\"code\":1000,\"data\":{\"maxRoadmaps\":-1,"
                        + "\"storageGb\":100}}", MediaType.APPLICATION_JSON));

        assertThat(client.getPlanLimits()).isEqualTo(new PlanLimitsResponse(-1, 100));
    }

    @Test
    void checksQuizGradingBalanceThroughTheInternalPaymentEndpoint() {
        server.expect(requestTo("/api/v1/internal/credits/balance?userId=student"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Internal-Api-Key", "test-internal-key"))
                .andRespond(withSuccess("{\"code\":1000,\"data\":{\"balance\":2}}", MediaType.APPLICATION_JSON));

        assertThat(client.hasCreditsForQuizAiGrading("student", 1)).isTrue();
    }

    @Test
    void insufficientQuizGradingBalanceIsReturnedWithoutConsumingCredits() {
        server.expect(requestTo("/api/v1/internal/credits/balance?userId=student"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"code\":1000,\"data\":{\"balance\":0}}", MediaType.APPLICATION_JSON));

        assertThat(client.hasCreditsForQuizAiGrading("student", 1)).isFalse();
    }

    @Test
    void malformedQuizGradingBalanceFailsClosed() {
        server.expect(requestTo("/api/v1/internal/credits/balance?userId=student"))
                .andRespond(withSuccess("{\"code\":1000,\"data\":{\"balance\":\"1\"}}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.hasCreditsForQuizAiGrading("student", 1))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void invalidSchemasAndLimitsFailClosed() {
        for (String json : List.of(
                "{}",
                "{\"code\":9999,\"data\":{\"maxRoadmaps\":5,\"storageGb\":20}}",
                "{\"code\":1000,\"data\":{}}",
                "{\"code\":1000,\"data\":{\"maxRoadmaps\":-2,\"storageGb\":20}}",
                "{\"code\":1000,\"data\":{\"maxRoadmaps\":-1.5,\"storageGb\":20}}",
                "{\"code\":1000,\"data\":{\"maxRoadmaps\":5,\"storageGb\":-1}}",
                "{\"code\":1000,\"data\":{\"maxRoadmaps\":\"5\",\"storageGb\":20}}")) {
            server.reset();
            server.expect(requestTo("/api/v1/internal/subscriptions/plan-limits-for-user?userId=teacher"))
                    .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
            assertUnavailable();
            server.verify();
        }
    }

    @Test
    void upstreamErrorsDoNotLeakDetailsOrGrantUnlimitedAccess() {
        server.expect(requestTo("/api/v1/internal/subscriptions/plan-limits-for-user?userId=teacher"))
                .andRespond(withServerError().body("private detail"));
        assertUnavailable();

        server.reset();
        server.expect(requestTo("/api/v1/internal/subscriptions/plan-limits-for-user?userId=teacher"))
                .andRespond(withNoContent());
        assertUnavailable();

        server.reset();
        server.expect(requestTo("/api/v1/internal/subscriptions/plan-limits-for-user?userId=teacher"))
                .andRespond(withException(new SocketTimeoutException("timeout")));
        assertUnavailable();
    }

    private void assertUnavailable() {
        assertThatThrownBy(() -> client.getPlanLimits())
                .isInstanceOfSatisfying(AppException.class, exception -> {
                    assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_PLAN_LIMITS_UNAVAILABLE);
                    assertThat(exception.getMessage()).doesNotContain("private detail");
                });
    }
}
