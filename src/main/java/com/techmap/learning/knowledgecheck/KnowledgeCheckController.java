package com.techmap.learning.knowledgecheck;

import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;

import com.techmap.learning.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import com.techmap.shared.exception.ErrorCode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/v1/knowledge-check", "/learning/api/v1/knowledge-check"})
@PreAuthorize("hasRole('TEACHER')")
public class KnowledgeCheckController {
    private final KnowledgeCheckDraftService service;
    private final StoredNodeKnowledgeCheckSource sources;
    private final MongoKnowledgeCheckDraftStore store;
    public KnowledgeCheckController(KnowledgeCheckDraftService service, StoredNodeKnowledgeCheckSource sources,
                                    MongoKnowledgeCheckDraftStore store) {
        this.service = service; this.sources = sources; this.store = store;
    }
    public record GenerateRequest(SourceRef source, Set<Type> types, Difficulty difficulty, Map<Type, Object> counts) {
        public GenerateRequest(SourceRef source, Set<Type> types, Difficulty difficulty) { this(source, types, difficulty, null); }
    }
    public record SaveRequest(SourceRef source, List<Item> items) {}

    private Actor actor() {
        if (org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication() == null) {
            throw new DraftException(Reason.FORBIDDEN);
        }
        var actor = new Actor(AuthenticationUtil.getUserIdFromToken(), AuthenticationUtil.hasRole("TEACHER"));
        if (!actor.teacher()) throw new DraftException(Reason.FORBIDDEN);
        return actor;
    }
    private <T> ApiResponse<T> ok(T value) { return ApiResponse.<T>builder().result(value).build(); }

    @GetMapping("/source")
    public ApiResponse<SourceRef> source(@RequestParam String roadmapId, @RequestParam String nodeId,
            @RequestParam(required = false) String versionId) {
        return ok(sources.current(actor(), roadmapId, nodeId, versionId));
    }
    @GetMapping("/drafts/latest")
    public ApiResponse<KnowledgeCheckDraft> latest(@RequestParam String roadmapId, @RequestParam String nodeId,
            @RequestParam(required = false) String versionId) {
        var actor = actor();
        var ref = sources.current(actor, roadmapId, nodeId, versionId);
        return ok(store.latest(actor.userId(), ref).map(d -> service.read(actor, d.id())).orElse(null));
    }
    @GetMapping("/drafts")
    public ApiResponse<List<KnowledgeCheckDraft>> list(@RequestParam String roadmapId, @RequestParam String nodeId,
            @RequestParam(required = false) String versionId) {
        var actor = actor();
        var ref = sources.current(actor, roadmapId, nodeId, versionId);
        return ok(store.list(actor.userId(), ref).stream().map(d -> service.read(actor, d.id())).toList());
    }
    @GetMapping("/versions")
    public ApiResponse<List<RoadmapPublishedSource.Summary>> versions(@RequestParam String roadmapId) {
        return ok(sources.versions(actor(), roadmapId));
    }
    public record PublishRequest(SourceRef source) {}
    @PostMapping("/versions")
    public ApiResponse<RoadmapPublishedSource.Summary> publish(@RequestBody PublishRequest request) {
        if (request == null) throw new DraftException(Reason.INVALID_REQUEST);
        return ok(sources.publish(actor(), request.source()));
    }
    @PostMapping("/drafts")
    public ApiResponse<KnowledgeCheckDraft> generate(@RequestBody GenerateRequest request) {
        if (request == null) throw new DraftException(Reason.INVALID_REQUEST);
        return ok(service.generate(actor(), request.source(), request.types(), request.difficulty(), request.counts()));
    }
    @PostMapping("/quiz-preview")
    public ApiResponse<KnowledgeCheckDraft> generateQuizPreview(@RequestBody GenerateRequest request) {
        if (request == null) throw new DraftException(Reason.INVALID_REQUEST);
        return ok(service.generateQuizPreview(actor(), request.source(), request.types(), request.difficulty(), request.counts()));
    }
    @PostMapping("/flashcard-preview")
    public ApiResponse<KnowledgeCheckDraft> generateFlashcardPreview(@RequestBody GenerateRequest request) {
        if (request == null) throw new DraftException(Reason.INVALID_REQUEST);
        return ok(service.generateFlashcardPreview(actor(), request.source(), request.types(), request.difficulty(), request.counts()));
    }
    @GetMapping("/drafts/{id}")
    public ApiResponse<KnowledgeCheckDraft> read(@PathVariable String id) { return ok(service.read(actor(), id)); }
    @PutMapping("/drafts/{id}")
    public ApiResponse<KnowledgeCheckDraft> save(@PathVariable String id, @RequestBody SaveRequest request) {
        if (request == null) throw new DraftException(Reason.INVALID_REQUEST);
        var actor = actor();
        var draft = service.read(actor, id);
        if (!draft.source().equals(request.source())) throw new DraftException(Reason.SOURCE_CHANGED);
        return ok(service.update(actor, id, request.items()));
    }
    @PostMapping("/drafts/{id}/regenerate")
    public ApiResponse<KnowledgeCheckDraft> regenerate(@PathVariable String id, @RequestBody GenerateRequest request) {
        if (request == null) throw new DraftException(Reason.INVALID_REQUEST);
        return ok(service.regenerate(actor(), id, request.source(), request.types(), request.difficulty(), request.counts()));
    }
    @DeleteMapping("/drafts/{id}")
    public ApiResponse<Void> delete(@PathVariable String id) { service.delete(actor(), id); return ok(null); }

    @ExceptionHandler(DraftException.class)
    ResponseEntity<ApiResponse<Void>> failure(DraftException failure) {
        int status = switch (failure.reason()) {
            case FORBIDDEN -> 403;
            case NOT_FOUND -> 404;
            case SOURCE_CHANGED, CONFLICT, DRAFT_REPLACED -> 409;
            case INSUFFICIENT_CREDITS -> 402;
            case AI_TIMEOUT -> 504;
            case AI_UNAVAILABLE, SOURCE_UNAVAILABLE -> 503;
            case STORE_FAILED -> 500;
            case INVALID_AI_RESPONSE, GENERATION_FAILED -> 502;
            default -> 400;
        };
        return ResponseEntity.status(status).body(ApiResponse.<Void>builder().code(ErrorCode.KNOWLEDGE_CHECK_FAILED.getCode())
                .message(failure.reason().name()).build());
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiResponse<Void>> malformed(HttpMessageNotReadableException failure) {
        return failure(new DraftException(Reason.INVALID_REQUEST));
    }
    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<ApiResponse<Void>> unavailable(RuntimeException failure) {
        return failure(new DraftException(Reason.STORE_FAILED));
    }
}
