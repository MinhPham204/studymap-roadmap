package com.techmap.roadmap.service;

import com.techmap.shared.exception.*;
import org.junit.jupiter.api.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.springframework.http.*;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class PaymentRestClientTest {
    RestTemplate rest = new RestTemplate();
    MockRestServiceServer server = MockRestServiceServer.bindTo(rest).build();
    PaymentRestClient client = new PaymentRestClient(rest);
    @BeforeEach void login() {
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
                Jwt.withTokenValue("unit-fake").header("alg", "none").subject("teacher").build()));
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    @Test void consumesExactProviderEnvelopeAndForwardsJwt() {
        server.expect(requestTo("/api/v1/subscriptions/current/plan-limits")).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer unit-fake"))
                .andRespond(withSuccess("{\"code\":1000,\"data\":{\"maxRoadmaps\":3,\"maxStoragePerRoadmap\":1073741824}}", MediaType.APPLICATION_JSON));
        var response = client.getPlanLimits();
        assertThat(response.maxRoadmaps()).isEqualTo(3); assertThat(response.maxStoragePerRoadmap()).isEqualTo(1073741824L);
        server.verify();
    }
    @Test void acceptsUnlimitedWithoutConvertingItToZero() {
        server.expect(anything()).andRespond(withSuccess("{\"code\":1000,\"data\":{\"maxRoadmaps\":-1,\"maxStoragePerRoadmap\":107374182400}}", MediaType.APPLICATION_JSON));
        assertThat(client.getPlanLimits().maxRoadmaps()).isEqualTo(-1);
    }
    @Test void invalidSchemasAndNumbersFailClosed() {
        for (String json : java.util.List.of("{}", "{\"code\":9999}", "{\"code\":1000,\"data\":{}}",
                "{\"code\":1000,\"data\":{\"maxRoadmaps\":-2,\"maxStoragePerRoadmap\":10}}",
                "{\"code\":1000,\"data\":{\"maxRoadmaps\":-1.5,\"maxStoragePerRoadmap\":10}}",
                "{\"code\":1000,\"data\":{\"maxRoadmaps\":3,\"maxStoragePerRoadmap\":0}}",
                "{\"code\":1000,\"data\":{\"maxRoadmaps\":\"3\",\"maxStoragePerRoadmap\":10}}")) {
            server.reset(); server.expect(anything()).andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
            unavailable(); server.verify();
        }
    }
    @Test void upstreamErrorsDoNotLeakOrBecomeUnlimited() {
        server.expect(anything()).andRespond(withServerError().body("private detail")); unavailable();
        server.reset(); server.expect(anything()).andRespond(withNoContent()); unavailable();
        server.reset(); server.expect(anything()).andRespond(withException(new java.net.SocketTimeoutException("timeout"))); unavailable();
    }
    void unavailable() {
        assertThatThrownBy(() -> client.getPlanLimits()).isInstanceOfSatisfying(AppException.class,
                e -> { assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_PLAN_LIMITS_UNAVAILABLE);
                       assertThat(e.getMessage()).doesNotContain("private detail"); });
    }
}
