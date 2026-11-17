package com.techmap.learning.community;

import static com.techmap.learning.community.CommunityDtos.*;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Admin-only review of new posts and revisions, and handling of reported content. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/community")
@PreAuthorize("hasRole('ADMIN')")
public class AdminCommunityModerationController {
    private final CommunityModerationService service;
    private <T> ApiResponse<T> ok(T result) { return ApiResponse.<T>builder().result(result).build(); }

    @GetMapping("/submissions")
    public ApiResponse<?> submissions(@RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return ok(service.submissions(page, size));
    }
    @PostMapping("/posts/{postId}/approve")
    public ApiResponse<?> approve(@PathVariable String postId, @Valid @RequestBody ReviewRequest request) {
        service.approve(postId, request.submittedAt()); return ok(null);
    }
    @PostMapping("/posts/{postId}/reject")
    public ApiResponse<?> reject(@PathVariable String postId, @Valid @RequestBody RejectRequest request) {
        service.reject(postId, request.submittedAt(), request.reason()); return ok(null);
    }
    @PostMapping("/search/reindex")
    public ApiResponse<?> reindexSearch() { return ok(service.reindexSearch()); }
    @GetMapping("/reports")
    public ApiResponse<?> reports(@RequestParam(defaultValue="OPEN") String status,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return ok(service.reportQueue(status, page, size));
    }
    @PostMapping("/reports/{targetType}/{targetId}/resolve")
    public ApiResponse<?> resolve(@PathVariable CommunityTargetType targetType, @PathVariable String targetId,
            @Valid @RequestBody ResolveRequest request) {
        service.resolve(targetType, targetId, request.action(), request.note()); return ok(null);
    }
    @PostMapping("/content/{targetType}/{targetId}/restore")
    public ApiResponse<?> restore(@PathVariable CommunityTargetType targetType, @PathVariable String targetId) {
        service.restore(targetType, targetId); return ok(null);
    }

    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiResponse<Void>> failure(AppException exception) { return error(exception.getErrorCode()); }
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> forbidden(AccessDeniedException exception) { return error(ErrorCode.FORBIDDEN); }
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiResponse<Void>> invalid(Exception exception) { return error(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
    private ResponseEntity<ApiResponse<Void>> error(ErrorCode code) {
        return ResponseEntity.status(code.getStatusCode()).body(ApiResponse.<Void>builder().code(code.getCode()).message(code.getMessage()).build());
    }
}
