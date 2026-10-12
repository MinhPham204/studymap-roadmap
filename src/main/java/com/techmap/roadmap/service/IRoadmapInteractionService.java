package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.request.comment.CreateCommentRequest;
import com.techmap.roadmap.dto.request.reaction.CreateReactionRequest;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.dto.response.interaction.CommentResponse;
import com.techmap.roadmap.dto.response.interaction.ReactionResponse;

import java.util.List;

public interface IRoadmapInteractionService {
        CommentResponse createRoadmapComment(String roadmapId, CreateCommentRequest request);

        CommentResponse createNodeComment(String roadmapId, String nodeId, CreateCommentRequest request);

        Boolean deleteComment(String commentId);

        CommentResponse getCommentById(String commentId);

        PageResponse<CommentResponse> getRoadmapComments(String roadmapId, int page, int size);

        PageResponse<CommentResponse> getNodeComments(String roadmapId, String nodeId, int page, int size);

        ReactionResponse toggleRoadmapReaction(String roadmapId, CreateReactionRequest request);

        ReactionResponse toggleCommentReaction(String commentId, CreateReactionRequest request);

        List<ReactionResponse> getRoadmapReactions(String roadmapId);

        List<ReactionResponse> getCommentReactions(String commentId);
}