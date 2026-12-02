package com.techmap.roadmap.service.impl;

import com.memap.grpc.profile.UserProfileData;
import com.memap.grpc.profile.UserProfileResponse;
import com.techmap.roadmap.dto.request.comment.CreateCommentRequest;
import com.techmap.roadmap.dto.request.reaction.CreateReactionRequest;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.roadmap.dto.response.interaction.CommentResponse;
import com.techmap.roadmap.dto.response.interaction.ReactionResponse;
import com.techmap.roadmap.dto.response.interaction.UserProfileInfo;
import com.techmap.roadmap.entity.Comment;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.Reaction;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.EReactionContent;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.roadmap.repository.impl.CommentRepository;
import com.techmap.roadmap.repository.impl.ReactionRepository;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.IRoadmapInteractionService;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class RoadmapInteractionService implements IRoadmapInteractionService {
  CommentRepository commentRepository;
  ReactionRepository reactionRepository;
  RoadMapRepository roadMapRepository;
  IProfileGrpcClient profileGrpcClient;
  RoadmapVersionService roadmapVersionService;

  @Override
  public CommentResponse createRoadmapComment(String roadmapId, CreateCommentRequest request) {
    getAccessibleRoadmap(roadmapId);
    return createComment(roadmapId, null, request);
  }

  @Override
  public CommentResponse createNodeComment(String roadmapId, String nodeId, CreateCommentRequest request) {
    RoadMap roadMap = getAccessibleRoadmap(roadmapId);
    ensureNodeBelongsToRoadmap(roadmapId, roadMap, nodeId);

    return createComment(roadmapId, nodeId, request);
  }

  private CommentResponse createComment(String roadmapId, String nodeId, CreateCommentRequest request) {
    String replyTo = normalizeOptionalField(request.replyTo());
    if (replyTo != null) {
      validateReplyTarget(roadmapId, nodeId, replyTo);
    }

    Comment comment = Comment.builder()
        .roadmapId(roadmapId)
        .nodeId(nodeId)
        .replyTo(replyTo)
        .userId(AuthenticationUtil.getUserIdFromToken())
        .content(request.content().trim())
        .build();

    Comment savedComment = commentRepository.save(comment);
    return toCommentResponse(savedComment, getSingleProfile(savedComment.getUserId()), CommentReactionSummary.empty());
  }

  @Override
  public Boolean deleteComment(String commentId) {
    Comment comment = commentRepository.findByIdAndIsDeletedFalse(commentId)
        .orElseThrow(() -> new AppException(ErrorCode.COMMENT_NOT_FOUND));

    getAccessibleRoadmap(comment.getRoadmapId());
    ensureCanDeleteComment(comment);
    commentRepository.softDelete(comment);
    return true;
  }

  @Override
  public CommentResponse getCommentById(String commentId) {
    Comment comment = commentRepository.findByIdAndIsDeletedFalse(commentId)
        .orElseThrow(() -> new AppException(ErrorCode.COMMENT_NOT_FOUND));

    getAccessibleRoadmap(comment.getRoadmapId());
    List<Comment> scopedComments = getScopedComments(comment.getRoadmapId(), comment.getNodeId());
    Map<String, CommentResponse> threadedResponses = buildThreadedCommentResponseMap(scopedComments);
    return threadedResponses.get(commentId);
  }

  @Override
  public PageResponse<CommentResponse> getRoadmapComments(String roadmapId, int page, int size) {
    getAccessibleRoadmap(roadmapId);
    return getPagedCommentThreads(roadmapId, null, page, size);
  }

  @Override
  public PageResponse<CommentResponse> getNodeComments(String roadmapId, String nodeId, int page, int size) {
    RoadMap roadMap = getAccessibleRoadmap(roadmapId);
    ensureNodeBelongsToRoadmap(roadmapId, roadMap, nodeId);

    return getPagedCommentThreads(roadmapId, nodeId, page, size);
  }

  private PageResponse<CommentResponse> getPagedCommentThreads(String roadmapId, String nodeId, int page, int size) {
    int normalizedPage = Math.max(page, 1);
    int normalizedSize = Math.max(size, 1);
    Pageable pageable = PageRequest.of(normalizedPage - 1, normalizedSize, Sort.by(Sort.Direction.DESC, "createdDate"));

    Page<Comment> rootCommentPage = nodeId == null
        ? commentRepository.findAllByRoadmapIdAndNodeIdIsNullAndReplyToIsNullAndIsDeletedFalse(roadmapId, pageable)
        : commentRepository.findAllByRoadmapIdAndNodeIdAndReplyToIsNullAndIsDeletedFalse(roadmapId, nodeId, pageable);

    if (rootCommentPage.isEmpty()) {
      return PageResponse.<CommentResponse>builder()
          .currentPage(normalizedPage)
          .pageSize(normalizedSize)
          .totalPages(rootCommentPage.getTotalPages())
          .totalElements(rootCommentPage.getTotalElements())
          .data(List.of())
          .build();
    }

    List<Comment> threadComments = collectThreadComments(roadmapId, nodeId, rootCommentPage.getContent());
    Map<String, CommentResponse> responseById = buildThreadedCommentResponseMap(threadComments);
    List<CommentResponse> rootResponses = rootCommentPage.getContent().stream()
        .map(Comment::getId)
        .map(responseById::get)
        .filter(Objects::nonNull)
        .toList();

    return PageResponse.<CommentResponse>builder()
        .currentPage(normalizedPage)
        .pageSize(normalizedSize)
        .totalPages(rootCommentPage.getTotalPages())
        .totalElements(rootCommentPage.getTotalElements())
        .data(rootResponses)
        .build();
  }

  private List<Comment> collectThreadComments(String roadmapId, String nodeId, List<Comment> rootComments) {
    if (rootComments.isEmpty()) {
      return List.of();
    }

    Map<String, Comment> commentsById = new LinkedHashMap<>();
    rootComments.forEach(comment -> commentsById.put(comment.getId(), comment));

    List<String> parentIds = rootComments.stream().map(Comment::getId).toList();
    while (!parentIds.isEmpty()) {
      List<Comment> childComments = findRepliesByParentIds(roadmapId, nodeId, parentIds);
      if (childComments.isEmpty()) {
        break;
      }

      List<String> nextParentIds = new ArrayList<>();
      for (Comment child : childComments) {
        if (commentsById.putIfAbsent(child.getId(), child) == null) {
          nextParentIds.add(child.getId());
        }
      }
      parentIds = nextParentIds;
    }

    return new ArrayList<>(commentsById.values());
  }

  private List<Comment> findRepliesByParentIds(String roadmapId, String nodeId, List<String> parentIds) {
    if (parentIds.isEmpty()) {
      return List.of();
    }

    return nodeId == null
        ? commentRepository.findAllByRoadmapIdAndNodeIdIsNullAndReplyToInAndIsDeletedFalseOrderByCreatedDateAsc(
            roadmapId,
            parentIds)
        : commentRepository.findAllByRoadmapIdAndNodeIdAndReplyToInAndIsDeletedFalseOrderByCreatedDateAsc(
            roadmapId,
            nodeId,
            parentIds);
  }

  @Override
  public ReactionResponse toggleRoadmapReaction(String roadmapId, CreateReactionRequest request) {
    getAccessibleRoadmap(roadmapId);
    return toggleReaction(request.content(), roadmapId, null);
  }

  @Override
  public ReactionResponse toggleCommentReaction(String commentId, CreateReactionRequest request) {
    Comment comment = getAccessibleComment(commentId);
    return toggleReaction(request.content(), null, comment.getId());
  }

  @Override
  public List<ReactionResponse> getRoadmapReactions(String roadmapId) {
    getAccessibleRoadmap(roadmapId);
    return enrichReactionResponses(
        reactionRepository.findAllByRoadmapIdAndIsDeletedFalseOrderByCreatedDateAsc(roadmapId));
  }

  @Override
  public List<ReactionResponse> getCommentReactions(String commentId) {
    Comment comment = getAccessibleComment(commentId);
    return enrichReactionResponses(
        reactionRepository.findAllByCommentIdAndIsDeletedFalseOrderByCreatedDateAsc(comment.getId()));
  }

  private ReactionResponse toggleReaction(EReactionContent content, String roadmapId, String commentId) {
    String userId = AuthenticationUtil.getUserIdFromToken();
    Reaction reaction = findExistingReaction(userId, roadmapId, commentId)
        .orElseGet(() -> Reaction.builder()
            .userId(userId)
            .roadmapId(roadmapId)
            .commentId(commentId)
            .build());

    boolean sameContent = reaction.getContent() == content;
    boolean currentlyActive = Boolean.FALSE.equals(reaction.getIsDeleted()) || reaction.getIsDeleted() == null;

    reaction.setContent(content);
    reaction.setIsDeleted(currentlyActive && sameContent);

    Reaction savedReaction = reactionRepository.save(reaction);
    return toReactionResponse(savedReaction, getSingleProfile(savedReaction.getUserId()));
  }

  private RoadMap getAccessibleRoadmap(String roadmapId) {
    RoadMap roadMap = roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)
        .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));

    String userId = AuthenticationUtil.getUserIdFromToken();
    if (Objects.equals(roadMap.getOwnerId(), userId)) {
      return roadMap;
    }
    if (roadMap.getScope() == EAccessStatusRoadmap.PUBLIC) {
      return roadMap;
    }

    boolean hasAccess = roadMap.getPermissions() != null && roadMap.getPermissions().stream()
        .filter(permission -> Objects.equals(permission.getUserId(), userId))
        .map(RoadMapAccessPermission::getPermission)
        .anyMatch(permission -> permission == ERoadMapPermission.VIEW
            || permission == ERoadMapPermission.EDIT
            || permission == ERoadMapPermission.OWNER);

    if (!hasAccess) {
      throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
    }

    return roadMap;
  }

  private void ensureNodeBelongsToRoadmap(String roadmapId, RoadMap roadMap, String nodeId) {
    if (!StringUtils.hasText(nodeId)) {
      throw new AppException(ErrorCode.NODE_NOT_EXISTED);
    }

    List<Node> learnerNodes = roadMap.getNodes();
    if (roadMap.getScope() == EAccessStatusRoadmap.PUBLIC) {
      var published = roadmapVersionService.getCurrent(roadmapId);
      learnerNodes = published == null ? null : published.nodes();
    }
    boolean nodeExists = learnerNodes != null && learnerNodes.stream()
        .map(Node::getNodeId)
        .anyMatch(nodeId::equals);

    if (!nodeExists) {
      throw new AppException(ErrorCode.NODE_NOT_EXISTED);
    }
  }

  private void ensureCanDeleteComment(Comment comment) {
    String userId = AuthenticationUtil.getUserIdFromToken();
    if (!Objects.equals(comment.getUserId(), userId)) {
      throw new AppException(ErrorCode.FORBIDDEN);
    }
  }

  private Comment getAccessibleComment(String commentId) {
    Comment comment = commentRepository.findByIdAndIsDeletedFalse(commentId)
        .orElseThrow(() -> new AppException(ErrorCode.COMMENT_NOT_FOUND));
    getAccessibleRoadmap(comment.getRoadmapId());
    return comment;
  }

  private void validateReplyTarget(String roadmapId, String nodeId, String replyTo) {
    Comment parentComment = commentRepository.findByIdAndIsDeletedFalse(replyTo)
        .orElseThrow(() -> new AppException(ErrorCode.COMMENT_NOT_FOUND));

    boolean sameRoadmap = Objects.equals(roadmapId, parentComment.getRoadmapId());
    boolean sameTarget = Objects.equals(nodeId, parentComment.getNodeId());

    if (!sameRoadmap || !sameTarget) {
      throw new AppException(ErrorCode.INVALID_COMMENT_REPLY_TARGET);
    }
  }

  private String normalizeOptionalField(String value) {
    if (!StringUtils.hasText(value)) {
      return null;
    }
    return value.trim();
  }

  private List<Comment> getScopedComments(String roadmapId, String nodeId) {
    if (nodeId == null) {
      return commentRepository.findAllByRoadmapIdAndNodeIdIsNullAndIsDeletedFalseOrderByCreatedDateAsc(roadmapId);
    }

    return commentRepository.findAllByRoadmapIdAndNodeIdAndIsDeletedFalseOrderByCreatedDateAsc(roadmapId, nodeId);
  }

  private Map<String, CommentResponse> buildThreadedCommentResponseMap(List<Comment> comments) {
    if (comments.isEmpty()) {
      return Map.of();
    }

    List<String> userIds = comments.stream()
        .map(Comment::getUserId)
        .filter(StringUtils::hasText)
        .collect(java.util.stream.Collectors.collectingAndThen(
            java.util.stream.Collectors.toCollection(LinkedHashSet::new),
            List::copyOf));

    Map<String, UserProfileData> profiles = profileGrpcClient.getUserProfiles(userIds);
    String currentUserId = AuthenticationUtil.getUserIdFromToken();
    Map<String, CommentReactionSummary> reactionSummaryByCommentId = getReactionSummaryByCommentIds(comments,
        currentUserId);
    Map<String, CommentResponse> responseById = new LinkedHashMap<>();
    Map<String, List<CommentResponse>> repliesByParentId = new LinkedHashMap<>();

    for (Comment comment : comments) {
      CommentResponse response = toCommentResponse(
          comment,
          getBatchProfile(comment.getUserId(), profiles),
          reactionSummaryByCommentId.getOrDefault(comment.getId(), CommentReactionSummary.empty()));
      responseById.put(comment.getId(), response);

      if (StringUtils.hasText(comment.getReplyTo())) {
        repliesByParentId.computeIfAbsent(comment.getReplyTo(), ignored -> new ArrayList<>()).add(response);
      }
    }

    responseById.forEach((commentId, response) -> {
      List<CommentResponse> replies = repliesByParentId.get(commentId);
      if (replies != null && !replies.isEmpty()) {
        response.setReplies(List.copyOf(replies));
      }
    });

    return responseById;
  }

  private CommentResponse toCommentResponse(Comment comment, UserProfileInfo authorProfile,
      CommentReactionSummary reactionSummary) {
    return CommentResponse.builder()
        .id(comment.getId())
        .roadmapId(comment.getRoadmapId())
        .nodeId(comment.getNodeId())
        .replyTo(comment.getReplyTo())
        .userId(comment.getUserId())
        .content(comment.getContent())
        .likeCount(reactionSummary.likeCount())
        .dislikeCount(reactionSummary.dislikeCount())
        .userReaction(reactionSummary.userReaction())
        .authorProfile(authorProfile)
        .createdDate(comment.getCreatedDate())
        .updatedDate(comment.getUpdatedDate())
        .build();
  }

  private Map<String, CommentReactionSummary> getReactionSummaryByCommentIds(List<Comment> comments,
      String currentUserId) {
    List<String> commentIds = comments.stream().map(Comment::getId).toList();
    if (commentIds.isEmpty()) {
      return Map.of();
    }

    List<Reaction> reactions = reactionRepository.findAllByCommentIdInAndIsDeletedFalse(commentIds);
    if (reactions.isEmpty()) {
      return Collections.emptyMap();
    }

    Map<String, Long> likeCountByCommentId = new HashMap<>();
    Map<String, Long> dislikeCountByCommentId = new HashMap<>();
    Map<String, String> userReactionByCommentId = new HashMap<>();

    for (Reaction reaction : reactions) {
      String commentId = reaction.getCommentId();
      if (!StringUtils.hasText(commentId)) {
        continue;
      }

      if (reaction.getContent() == EReactionContent.LIKE) {
        likeCountByCommentId.merge(commentId, 1L, Long::sum);
      }

      if (isDislikeReaction(reaction.getContent())) {
        dislikeCountByCommentId.merge(commentId, 1L, Long::sum);
      }

      if (Objects.equals(currentUserId, reaction.getUserId())) {
        String mappedUserReaction = mapUserReaction(reaction.getContent());
        if (mappedUserReaction != null) {
          userReactionByCommentId.put(commentId, mappedUserReaction);
        }
      }
    }

    Map<String, CommentReactionSummary> summaryByCommentId = new HashMap<>();
    for (String commentId : commentIds) {
      summaryByCommentId.put(commentId, new CommentReactionSummary(
          likeCountByCommentId.getOrDefault(commentId, 0L),
          dislikeCountByCommentId.getOrDefault(commentId, 0L),
          userReactionByCommentId.get(commentId)));
    }

    return summaryByCommentId;
  }

  private boolean isDislikeReaction(EReactionContent content) {
    return content == EReactionContent.DISLIKE;
  }

  private String mapUserReaction(EReactionContent content) {
    if (content == EReactionContent.LIKE) {
      return "like";
    }
    if (isDislikeReaction(content)) {
      return "dislike";
    }
    return null;
  }

  private record CommentReactionSummary(long likeCount, long dislikeCount, String userReaction) {
    private static CommentReactionSummary empty() {
      return new CommentReactionSummary(0L, 0L, null);
    }
  }

  private java.util.Optional<Reaction> findExistingReaction(String userId, String roadmapId, String commentId) {
    if (StringUtils.hasText(roadmapId)) {
      return reactionRepository.findByUserIdAndRoadmapId(userId, roadmapId);
    }

    return reactionRepository.findByUserIdAndCommentId(userId, commentId);
  }

  private List<ReactionResponse> enrichReactionResponses(List<Reaction> reactions) {
    if (reactions.isEmpty()) {
      return List.of();
    }

    List<String> userIds = reactions.stream()
        .map(Reaction::getUserId)
        .filter(StringUtils::hasText)
        .collect(java.util.stream.Collectors.collectingAndThen(
            java.util.stream.Collectors.toCollection(LinkedHashSet::new),
            List::copyOf));

    Map<String, UserProfileData> profiles = profileGrpcClient.getUserProfiles(userIds);
    return reactions.stream()
        .map(reaction -> toReactionResponse(reaction, getBatchProfile(reaction.getUserId(), profiles)))
        .toList();
  }

  private ReactionResponse toReactionResponse(Reaction reaction, UserProfileInfo actorProfile) {
    return ReactionResponse.builder()
        .id(reaction.getId())
        .userId(reaction.getUserId())
        .roadmapId(reaction.getRoadmapId())
        .commentId(reaction.getCommentId())
        .content(reaction.getContent() == null ? null : reaction.getContent().name())
        .isDeleted(reaction.getIsDeleted())
        .actorProfile(actorProfile)
        .createdDate(reaction.getCreatedDate())
        .updatedDate(reaction.getUpdatedDate())
        .build();
  }

  private UserProfileInfo getSingleProfile(String userId) {
    UserProfileResponse response = profileGrpcClient.getUserProfile(userId);

    if (response.getFound()) {
      return UserProfileInfo.builder()
          .userId(response.getUserId())
          .displayName(response.getDisplayName())
          .avatarUrl(response.getAvatarUrl())
          .build();
    }

    return emptyProfile(userId);
  }

  private UserProfileInfo getBatchProfile(String userId, Map<String, UserProfileData> profiles) {
    UserProfileData profile = profiles.get(userId);
    if (profile == null) {
      return emptyProfile(userId);
    }

    return UserProfileInfo.builder()
        .userId(userId)
        .displayName(profile.getDisplayName())
        .avatarUrl(profile.getAvatarUrl())
        .build();
  }

  private UserProfileInfo emptyProfile(String userId) {
    return UserProfileInfo.builder()
        .userId(userId)
        .displayName("")
        .avatarUrl("")
        .build();
  }
}
