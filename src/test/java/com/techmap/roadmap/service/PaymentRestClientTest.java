package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class PaymentRestClientTest {
    private MockRestServiceServer server;
    private PaymentRestClient client;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        client = new PaymentRestClient(restTemplate);
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "RS256").subject("teacher").build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(jwt, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({"5,1", "50,20"})
    void readsEffectivePlanLimitsAndForwardsBearerToken(int expectedRoadmaps, int storageGb) {
        server.expect(requestTo("/api/v1/subscriptions/current/plan-limits"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer test-token"))
                .andRespond(withSuccess("{\"code\":1000,\"data\":{\"planType\":\"PRO\",\"maxRoadmaps\":"
                        + expectedRoadmaps + ",\"storageGb\":" + storageGb + "}}", MediaType.APPLICATION_JSON));
        assertThat(client.getPlanLimits()).isEqualTo(new PlanLimitsResponse(expectedRoadmaps, storageGb));
    }

    @ParameterizedTest
    @CsvSource({"{}", "{\"data\":{}}", "{\"data\":{\"planType\":\"UNKNOWN\"}}"})
    void invalidSubscriptionDoesNotGrantUnlimitedAccess(String response) {
        server.expect(requestTo("/api/v1/subscriptions/current/plan-limits"))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        assertThatIllegalStateException().isThrownBy(client::getPlanLimits);
    }

    @Test
    void paymentFailureIsNotTreatedAsFreeOrUnlimited() {
        server.expect(requestTo("/api/v1/subscriptions/current/plan-limits"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(client::getPlanLimits).isInstanceOf(org.springframework.web.client.HttpServerErrorException.class);
    }
}
