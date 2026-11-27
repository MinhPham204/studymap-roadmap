package com.techmap.learning.knowledgecheck;

import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class KnowledgeCheckAiTransportTest {
    private final RestTemplate rest = new RestTemplate();
    private final SourceSnapshot source = new SourceSnapshot(new SourceRef("r", "n", SourceKind.DRAFT, "rev", null), "Lesson", "teacher");
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    private KnowledgeCheckRuntimeConfig.AiTransport transport() {
        var jwt = new Jwt("test-token", Instant.EPOCH, Instant.MAX, java.util.Map.of("alg", "none"), java.util.Map.of("sub", "teacher"));
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        return new KnowledgeCheckRuntimeConfig.AiTransport(rest, "https://ai.invalid", "test-only-key");
    }

    @Test void transportForwardsServerSnapshotAndTokenAndAssignsItemIds() {
        var server = MockRestServiceServer.bindTo(rest).build();
        server.expect(requestTo("https://ai.invalid/internal/knowledge-check/generate"))
                .andExpect(header("X-Knowledge-Check-Key", "test-only-key"))
                .andExpect(header("Authorization", "Bearer test-token"))
                .andExpect(jsonPath("$.source.plainText").value("Lesson"))
                .andExpect(jsonPath("$.counts.SHORT_ANSWER").value(2))
                .andRespond(withSuccess("{\"result\":{\"roadmapId\":\"r\",\"nodeId\":\"n\",\"revision\":\"rev\",\"items\":[{\"type\":\"SHORT_ANSWER\",\"prompt\":\"Q\",\"answer\":\"A\",\"explanation\":\"Why\",\"options\":[]}]}}", MediaType.APPLICATION_JSON));
        var result = transport().generate(source, Set.of(Type.SHORT_ANSWER), Difficulty.EASY, java.util.Map.of(Type.SHORT_ANSWER, 2));
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().id()).isNotBlank();
        server.verify();
    }

    @Test void providerFailureIsSanitizedAndWrongRevisionIsRejected() {
        var server = MockRestServiceServer.bindTo(rest).build();
        server.expect(anything()).andRespond(withStatus(HttpStatus.GATEWAY_TIMEOUT).body("private provider detail"));
        assertThatThrownBy(() -> transport().generate(source, Set.of(Type.SHORT_ANSWER), Difficulty.EASY))
                .isInstanceOfSatisfying(DraftException.class, e -> assertThat(e.reason()).isEqualTo(Reason.AI_TIMEOUT));
        server.verify(); server.reset();
        server.expect(anything()).andRespond(withSuccess("{\"result\":{\"roadmapId\":\"r\",\"nodeId\":\"n\",\"revision\":\"wrong\",\"items\":[]}}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> transport().generate(source, Set.of(Type.SHORT_ANSWER), Difficulty.EASY))
                .isInstanceOfSatisfying(DraftException.class, e -> assertThat(e.reason()).isEqualTo(Reason.SOURCE_CHANGED));
        server.verify();
    }

    @Test void outOfCreditIsReportedAsSuchWhileOtherServerErrorsStayUnavailable() {
        var server = MockRestServiceServer.bindTo(rest).build();
        server.expect(anything()).andRespond(withStatus(HttpStatus.PAYMENT_REQUIRED).body("private billing detail"));
        assertThatThrownBy(() -> transport().generate(source, Set.of(Type.SHORT_ANSWER), Difficulty.EASY))
                .isInstanceOfSatisfying(DraftException.class, e -> assertThat(e.reason()).isEqualTo(Reason.INSUFFICIENT_CREDITS));
        server.verify(); server.reset();
        // The AI service answers 503 when payment-service is down; that is a temporary outage, not missing credit.
        server.expect(anything()).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> transport().generate(source, Set.of(Type.SHORT_ANSWER), Difficulty.EASY))
                .isInstanceOfSatisfying(DraftException.class, e -> assertThat(e.reason()).isEqualTo(Reason.AI_UNAVAILABLE));
        server.verify(); server.reset();
        // A reused idempotency key is not a credit problem either.
        server.expect(anything()).andRespond(withStatus(HttpStatus.CONFLICT));
        assertThatThrownBy(() -> transport().generate(source, Set.of(Type.SHORT_ANSWER), Difficulty.EASY))
                .isInstanceOfSatisfying(DraftException.class, e -> assertThat(e.reason()).isEqualTo(Reason.AI_UNAVAILABLE));
        server.verify();
    }

    @Test void authorizationFailureRemainsForbiddenRatherThanUnavailable() {
        var server = MockRestServiceServer.bindTo(rest).build();
        for (var status : java.util.List.of(HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN)) {
            server.expect(anything()).andRespond(withStatus(status).body("private security detail"));
            assertThatThrownBy(() -> transport().generate(source, Set.of(Type.SHORT_ANSWER), Difficulty.EASY))
                    .isInstanceOfSatisfying(DraftException.class, e -> assertThat(e.reason()).isEqualTo(Reason.FORBIDDEN));
            server.verify(); server.reset();
        }
    }

    @Test void missingConfigNeverUsesNetworkOrNeedsAnAuthenticatedToken() {
        assertThatThrownBy(() -> new KnowledgeCheckRuntimeConfig.AiTransport(rest, "", "")
                .generate(source, Set.of(Type.SHORT_ANSWER), Difficulty.EASY))
                .isInstanceOfSatisfying(DraftException.class, e -> assertThat(e.reason()).isEqualTo(Reason.AI_UNAVAILABLE));
    }
}
