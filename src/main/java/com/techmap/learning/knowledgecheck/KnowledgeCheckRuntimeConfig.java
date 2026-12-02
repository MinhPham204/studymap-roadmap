package com.techmap.learning.knowledgecheck;

import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;

import com.techmap.shared.utils.AuthenticationUtil;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

@Configuration
public class KnowledgeCheckRuntimeConfig {
    @Bean
    KnowledgeCheckDraftService knowledgeCheckDraftService(StoredNodeKnowledgeCheckSource source,
            MongoKnowledgeCheckDraftStore store, KnowledgeCheckSourceTransactions transactions, RestTemplateBuilder builder,
            @Value("${app.knowledge-check.ai-base-url:}") String baseUrl,
            @Value("${app.knowledge-check.internal-api-key:}") String key) {
        var rest = builder.connectTimeout(Duration.ofSeconds(5)).readTimeout(Duration.ofSeconds(60)).build();
        return new KnowledgeCheckDraftService(source, new AiTransport(rest, baseUrl, key), transactions.guard(store));
    }

    /** Missing configuration fails closed rather than generating fake content in production. */
    public static final class AiTransport implements GenerationPort {
        private final RestTemplate rest;
        private final String url;
        private final String key;
        public AiTransport(RestTemplate rest, String url, String key) { this.rest = rest; this.url = url; this.key = key; }
        public List<Item> generate(SourceSnapshot source, Set<Type> types, Difficulty difficulty) {
            return generate(source, types, difficulty, types.stream().collect(java.util.stream.Collectors.toMap(t -> t, t -> 1)));
        }
        @Override
        public List<Item> generate(SourceSnapshot source, Set<Type> types, Difficulty difficulty, Map<Type, Integer> counts) {
            if (url.isBlank() || key.isBlank()) throw new DraftException(Reason.AI_UNAVAILABLE);
            var headers = new HttpHeaders();
            headers.set(HttpHeaders.AUTHORIZATION, AuthenticationUtil.getRawTokenString());
            headers.set("X-Knowledge-Check-Key", key);
            var body = new AiRequest(new AiSource(source.ref().roadmapId(), source.ref().nodeId(),
                    source.ref().revision(), source.plainText()), types, difficulty, counts);
            try {
                var response = rest.postForObject(url.replaceAll("/+$", "") + "/internal/knowledge-check/generate",
                        new HttpEntity<>(body, headers), AiEnvelope.class);
                if (response == null || response.result() == null || response.result().items() == null) {
                    throw new DraftException(Reason.INVALID_AI_RESPONSE);
                }
                var generated = response.result();
                if (!source.ref().roadmapId().equals(generated.roadmapId()) || !source.ref().nodeId().equals(generated.nodeId())
                        || !source.ref().revision().equals(generated.revision())) throw new DraftException(Reason.SOURCE_CHANGED);
                return generated.items().stream().map(i -> new Item(UUID.randomUUID().toString(), i.type(), i.prompt(),
                        i.answer(), i.explanation(), i.options())).toList();
            } catch (ResourceAccessException failure) {
                Throwable cause = failure;
                while (cause != null) {
                    if (cause instanceof java.net.SocketTimeoutException) throw new DraftException(Reason.AI_TIMEOUT);
                    cause = cause.getCause();
                }
                throw new DraftException(Reason.AI_UNAVAILABLE);
            } catch (RestClientResponseException failure) {
                var status = failure.getStatusCode().value();
                // 402 from the AI service means the teacher is out of credit; nothing was generated or saved.
                throw new DraftException(status == 402 ? Reason.INSUFFICIENT_CREDITS
                        : status == 504 ? Reason.AI_TIMEOUT
                        : status == 401 || status == 403 ? Reason.FORBIDDEN
                        : status == 422 ? Reason.INVALID_AI_RESPONSE : Reason.AI_UNAVAILABLE);
            } catch (DraftException safe) { throw safe; }
            catch (RuntimeException failure) { throw new DraftException(Reason.INVALID_AI_RESPONSE); }
        }
    }
    public record AiSource(String roadmapId, String nodeId, String revision, String plainText) {}
    public record AiRequest(AiSource source, Set<Type> types, Difficulty difficulty, Map<Type, Integer> counts) {}
    public record AiItem(Type type, String prompt, String answer, String explanation, List<Option> options) {}
    public record AiGenerated(String roadmapId, String nodeId, String revision, List<AiItem> items) {}
    public record AiEnvelope(AiGenerated result) {}
}
