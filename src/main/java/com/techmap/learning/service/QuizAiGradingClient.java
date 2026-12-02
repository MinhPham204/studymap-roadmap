package com.techmap.learning.service;

import com.techmap.shared.utils.AuthenticationUtil;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.client.RestClientResponseException;
import java.time.Duration;

@Component
public class QuizAiGradingClient {
    private final RestTemplate rest;
    private final String url;
    private final String key;
    private final long creditPerQuestion;
    public QuizAiGradingClient(RestTemplateBuilder builder,
            @Value("${app.knowledge-check.ai-base-url:}") String baseUrl,
            @Value("${app.knowledge-check.internal-api-key:}") String key,
            @Value("${app.quiz.ai-grading.credit-per-question:1}") long creditPerQuestion) {
        if (creditPerQuestion < 1) throw new IllegalArgumentException("Quiz AI grading cost must be positive");
        this.rest = builder.connectTimeout(Duration.ofSeconds(5)).readTimeout(Duration.ofSeconds(60)).build();
        this.url = baseUrl == null ? "" : baseUrl;
        this.key = key == null ? "" : key;
        this.creditPerQuestion = creditPerQuestion;
    }
    public List<GradeResult> grade(List<GradeItem> items) {
        if (url.isBlank() || key.isBlank()) throw new IllegalStateException("AI grading is unavailable");
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, AuthenticationUtil.getRawTokenString());
        headers.set("X-Knowledge-Check-Key", key);
        try {
            Envelope envelope = rest.postForObject(url.replaceAll("/+$", "") + "/internal/quiz-grading",
                    new HttpEntity<>(Map.of("items", items), headers), Envelope.class);
            if (envelope == null || envelope.result() == null || envelope.result().results() == null)
                throw new IllegalStateException("AI grading returned an invalid response");
            return envelope.result().results();
        } catch (RestClientResponseException failure) {
            throw new IllegalStateException("AI grading is unavailable", failure);
        }
    }
    public record GradeItem(String questionId, String question, String referenceAnswer, String learnerAnswer) {}
    public record GradeResult(String questionId, Boolean correct, String feedback) {}
    public record Payload(List<GradeResult> results) {}
    public record Envelope(Payload result) {}
    public long creditPerQuestion() { return creditPerQuestion; }
}
