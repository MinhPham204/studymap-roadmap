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
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping({"/api/v1/community", "/learning/api/v1/community"})
public class CommunityController {
    private final CommunityService service;
    private final CommunityModerationService moderation;
    private <T> ApiResponse<T> ok(T result) { return ApiResponse.<T>builder().result(result).build(); }
    @GetMapping("/posts")
    public ApiResponse<?> feed(@RequestParam(required=false) String topicId,
            @RequestParam(required=false) CommunityPostType type,
            @RequestParam(defaultValue="recent") String sort, @RequestParam(required=false) String q,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return ok(service.feed(topicId,type,sort,q,page,size));
    }
    @GetMapping("/topics")
    public ApiResponse<?> topics() { return ok(service.listTopics()); }
    @PostMapping("/topics") @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<?> createTopic(@Valid @RequestBody TopicRequest request) { return ok(service.createTopic(request)); }
    @GetMapping("/topics/{topicId}/posts")
    public ApiResponse<?> posts(@PathVariable String topicId, @RequestParam(required=false) CommunityPostType type,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return ok(service.listPosts(topicId,type,page,size));
    }
    @PostMapping("/topics/{topicId}/posts") @PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
    public ApiResponse<?> createPost(@PathVariable String topicId,@Valid @RequestBody PostRequest request) { return ok(service.createPost(topicId,request)); }
    @GetMapping("/posts/mine")
    public ApiResponse<?> myPosts(@RequestParam(required=false) String status,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return ok(service.myPosts(status,page,size));
    }
    @GetMapping("/posts/{postId}")
    public ApiResponse<?> post(@PathVariable String postId) { return ok(service.readPost(postId)); }
    @PutMapping("/posts/{postId}") @PreAuthorize("isAuthenticated()")
    public ApiResponse<?> editPost(@PathVariable String postId,@Valid @RequestBody EditPostRequest request) { return ok(service.editPost(postId,request)); }
    @DeleteMapping("/posts/{postId}") @PreAuthorize("isAuthenticated()")
    public ApiResponse<?> deletePost(@PathVariable String postId) { service.deletePost(postId); return ok(null); }
    @GetMapping("/posts/{postId}/replies")
    public ApiResponse<?> replies(@PathVariable String postId,@RequestParam(defaultValue="oldest") String sort,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) { return ok(service.listReplies(postId,sort,page,size)); }
    @PostMapping("/posts/{postId}/replies") @PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
    public ApiResponse<?> createReply(@PathVariable String postId,@Valid @RequestBody ReplyRequest request) { return ok(service.createReply(postId,request)); }
    @PutMapping("/replies/{replyId}") @PreAuthorize("isAuthenticated()")
    public ApiResponse<?> editReply(@PathVariable String replyId,@Valid @RequestBody ReplyRequest request) { return ok(service.editReply(replyId,request)); }
    @DeleteMapping("/replies/{replyId}") @PreAuthorize("isAuthenticated()")
    public ApiResponse<?> deleteReply(@PathVariable String replyId) { service.deleteReply(replyId); return ok(null); }
    @PutMapping("/posts/{postId}/like") @PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
    public ApiResponse<?> likePost(@PathVariable String postId) { return ok(service.like(CommunityTargetType.POST,postId)); }
    @DeleteMapping("/posts/{postId}/like") @PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
    public ApiResponse<?> unlikePost(@PathVariable String postId) { return ok(service.unlike(CommunityTargetType.POST,postId)); }
    @PutMapping("/replies/{replyId}/like") @PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
    public ApiResponse<?> likeReply(@PathVariable String replyId) { return ok(service.like(CommunityTargetType.REPLY,replyId)); }
    @DeleteMapping("/replies/{replyId}/like") @PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
    public ApiResponse<?> unlikeReply(@PathVariable String replyId) { return ok(service.unlike(CommunityTargetType.REPLY,replyId)); }
    @PutMapping("/posts/{postId}/accepted-reply") @PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
    public ApiResponse<?> accept(@PathVariable String postId,@Valid @RequestBody AcceptedReplyRequest request) { return ok(service.acceptReply(postId,request.replyId())); }
    @DeleteMapping("/posts/{postId}/accepted-reply") @PreAuthorize("hasAnyRole('STUDENT','TEACHER')")
    public ApiResponse<?> unaccept(@PathVariable String postId) { return ok(service.unacceptReply(postId)); }
    @PostMapping("/posts/{postId}/report") @PreAuthorize("isAuthenticated()")
    public ApiResponse<?> reportPost(@PathVariable String postId,@Valid @RequestBody ReportRequest request) { moderation.report(CommunityTargetType.POST,postId,request); return ok(null); }
    @PostMapping("/replies/{replyId}/report") @PreAuthorize("isAuthenticated()")
    public ApiResponse<?> reportReply(@PathVariable String replyId,@Valid @RequestBody ReportRequest request) { moderation.report(CommunityTargetType.REPLY,replyId,request); return ok(null); }
    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiResponse<Void>> failure(AppException exception) {
        // A short reason (for example TOO_LONG for a clip) is part of the message so the client can say what is wrong.
        var code = exception.getErrorCode();
        return ResponseEntity.status(code.getStatusCode()).body(ApiResponse.<Void>builder().code(code.getCode())
                .message(exception.getDetail() == null ? code.getMessage() : code.getMessage() + ": " + exception.getDetail()).build());
    }
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> forbidden(AccessDeniedException exception) { return error(ErrorCode.FORBIDDEN); }
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiResponse<Void>> invalid(Exception exception) { return error(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
    private ResponseEntity<ApiResponse<Void>> error(ErrorCode code) {
        return ResponseEntity.status(code.getStatusCode()).body(ApiResponse.<Void>builder().code(code.getCode()).message(code.getMessage()).build());
    }
}
