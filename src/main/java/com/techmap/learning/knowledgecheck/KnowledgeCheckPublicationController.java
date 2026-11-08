package com.techmap.learning.knowledgecheck;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;
import com.techmap.learning.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/v1/knowledge-check", "/learning/api/v1/knowledge-check"})
@PreAuthorize("hasRole('TEACHER')")
public class KnowledgeCheckPublicationController {
    private final KnowledgeCheckPublicationService service;
    public KnowledgeCheckPublicationController(KnowledgeCheckPublicationService service) { this.service = service; }
    public record ReviewRequest(long editRevision) {}
    public record PublishRequest(long editRevision, KnowledgeCheckPublicationService.Settings settings) {}
    private Actor actor() {
        if (org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication() == null
                || !AuthenticationUtil.hasRole("TEACHER")) throw new DraftException(Reason.FORBIDDEN);
        return new Actor(AuthenticationUtil.getUserIdFromToken(), true);
    }
    @PostMapping("/drafts/{id}/approve")
    public ApiResponse<KnowledgeCheckPublicationService.Approval> approve(@PathVariable String id, @RequestBody ReviewRequest request) {
        if (request == null) throw new DraftException(Reason.INVALID_REQUEST);
        return ApiResponse.<KnowledgeCheckPublicationService.Approval>builder().result(service.approve(actor(), id, request.editRevision())).build();
    }
    @PostMapping("/drafts/{id}/publish")
    public ApiResponse<KnowledgeCheckPublicationService.Publication> publish(@PathVariable String id, @RequestBody PublishRequest request) {
        if (request == null) throw new DraftException(Reason.INVALID_REQUEST);
        return ApiResponse.<KnowledgeCheckPublicationService.Publication>builder().result(service.publish(actor(), id, request.editRevision(), request.settings())).build();
    }
    @GetMapping("/publications")
    public ApiResponse<List<KnowledgeCheckPublicationService.Publication>> list(@RequestParam String roadmapId, @RequestParam String nodeId,
            @RequestParam(required = false) String versionId) {
        return ApiResponse.<List<KnowledgeCheckPublicationService.Publication>>builder().result(service.list(actor(), roadmapId, nodeId, versionId)).build();
    }
    @ExceptionHandler(DraftException.class)
    ResponseEntity<ApiResponse<Void>> failure(DraftException failure) {
        int status = switch (failure.reason()) {
            case FORBIDDEN -> 403;
            case NOT_FOUND -> 404;
            case CONFLICT, SOURCE_CHANGED, DRAFT_REPLACED, APPROVAL_REQUIRED -> 409;
            case STORE_FAILED -> 500;
            default -> 400;
        };
        return ResponseEntity.status(status).body(ApiResponse.<Void>builder().code(1031).message(failure.reason().name()).build());
    }
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    ResponseEntity<ApiResponse<Void>> malformed() { return failure(new DraftException(Reason.INVALID_REQUEST)); }
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    ResponseEntity<ApiResponse<Void>> forbidden() { return failure(new DraftException(Reason.FORBIDDEN)); }
    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<ApiResponse<Void>> unavailable() { return failure(new DraftException(Reason.STORE_FAILED)); }
}
