package com.techmap.roadmap.controller;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.roadmap.dto.request.comment.CreateCommentRequest;
import com.techmap.roadmap.dto.request.reaction.CreateReactionRequest;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.dto.response.interaction.CommentResponse;
import com.techmap.roadmap.dto.response.interaction.ReactionResponse;
import com.techmap.roadmap.service.IRoadmapInteractionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("api/roadmap")
@Tag(name = "Roadmap interaction controller")
public class RoadmapInteractionController {
  IRoadmapInteractionService roadmapInteractionService;

  @Operation(summary = "Create roadmap comment")
  @PostMapping("/{roadmapId}/comments")
  public ApiResponse<CommentResponse> createRoadmapComment(
      @PathVariable String roadmapId,
      @Valid @RequestBody CreateCommentRequest request) {
    return ApiResponse.<CommentResponse>builder()
        .result(roadmapInteractionService.createRoadmapComment(roadmapId, request))
        .message("Comment created successfully")
        .build();
  }

  @Operation(summary = "Create node comment")
  @PostMapping("/{roadmapId}/nodes/{nodeId}/comments")
  public ApiResponse<CommentResponse> createNodeComment(
      @PathVariable String roadmapId,
      @PathVariable String nodeId,
      @Valid @RequestBody CreateCommentRequest request) {
    return ApiResponse.<CommentResponse>builder()
        .result(roadmapInteractionService.createNodeComment(roadmapId, nodeId, request))
        .message("Comment created successfully")
        .build();
  }

  @Operation(summary = "Delete comment by id")
  @DeleteMapping("/comments/{commentId}")
  public ApiResponse<Boolean> deleteComment(@PathVariable String commentId) {
    return ApiResponse.<Boolean>builder()
        .result(roadmapInteractionService.deleteComment(commentId))
        .message("Comment deleted successfully")
        .build();
  }

  @Operation(summary = "Get comment by id")
  @GetMapping("/comments/{commentId}")
  public ApiResponse<CommentResponse> getCommentById(@PathVariable String commentId) {
    return ApiResponse.<CommentResponse>builder()
        .result(roadmapInteractionService.getCommentById(commentId))
        .build();
  }

  @Operation(summary = "Get roadmap comments")
  @GetMapping("/{roadmapId}/comments")
  public ApiResponse<PageResponse<CommentResponse>> getRoadmapComments(
      @PathVariable String roadmapId,
      @RequestParam(value = "page", required = false, defaultValue = "1") int page,
      @RequestParam(value = "size", required = false, defaultValue = "10") int size) {
    return ApiResponse.<PageResponse<CommentResponse>>builder()
        .result(roadmapInteractionService.getRoadmapComments(roadmapId, page, size))
        .build();
  }

  @Operation(summary = "Get node comments")
  @GetMapping("/{roadmapId}/nodes/{nodeId}/comments")
  public ApiResponse<PageResponse<CommentResponse>> getNodeComments(
      @PathVariable String roadmapId,
      @PathVariable String nodeId,
      @RequestParam(value = "page", required = false, defaultValue = "1") int page,
      @RequestParam(value = "size", required = false, defaultValue = "10") int size) {
    return ApiResponse.<PageResponse<CommentResponse>>builder()
        .result(roadmapInteractionService.getNodeComments(roadmapId, nodeId, page, size))
        .build();
  }

  @Operation(summary = "Toggle roadmap reaction")
  @PostMapping("/{roadmapId}/reactions")
  public ApiResponse<ReactionResponse> toggleRoadmapReaction(
      @PathVariable String roadmapId,
      @Valid @RequestBody CreateReactionRequest request) {
    return ApiResponse.<ReactionResponse>builder()
        .result(roadmapInteractionService.toggleRoadmapReaction(roadmapId, request))
        .message("Reaction updated successfully")
        .build();
  }

  @Operation(summary = "Toggle comment reaction")
  @PostMapping("/comments/{commentId}/reactions")
  public ApiResponse<ReactionResponse> toggleCommentReaction(
      @PathVariable String commentId,
      @Valid @RequestBody CreateReactionRequest request) {
    return ApiResponse.<ReactionResponse>builder()
        .result(roadmapInteractionService.toggleCommentReaction(commentId, request))
        .message("Reaction updated successfully")
        .build();
  }

  @Operation(summary = "Get roadmap reactions")
  @GetMapping("/{roadmapId}/reactions")
  public ApiResponse<List<ReactionResponse>> getRoadmapReactions(@PathVariable String roadmapId) {
    return ApiResponse.<List<ReactionResponse>>builder()
        .result(roadmapInteractionService.getRoadmapReactions(roadmapId))
        .build();
  }

  @Operation(summary = "Get comment reactions")
  @GetMapping("/comments/{commentId}/reactions")
  public ApiResponse<List<ReactionResponse>> getCommentReactions(@PathVariable String commentId) {
    return ApiResponse.<List<ReactionResponse>>builder()
        .result(roadmapInteractionService.getCommentReactions(commentId))
        .build();
  }
}