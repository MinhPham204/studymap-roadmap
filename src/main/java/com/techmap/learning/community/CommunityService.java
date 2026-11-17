package com.techmap.learning.community;

import static com.techmap.learning.community.CommunityDtos.*;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jsoup.Jsoup;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CommunityService {
    private static final int EXCERPT_MAX = 200;
    private final CommunityTopicRepository topics;
    private final CommunityPostRepository posts;
    private final CommunityReplyRepository replies;
    private final RoadMapRepository roadmaps;
    private final MongoTemplate mongo;
    private final CommunityReactionRepository reactions;
    private final CommunityHtmlSanitizer sanitizer = new CommunityHtmlSanitizer();
    /** Optional: absent in unit tests that build the service by hand. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CommunityNotifier notifier;
    void setNotifier(CommunityNotifier notifier) { this.notifier = notifier; }
    /** Optional: only needed when a post carries a clip. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.techmap.roadmap.grpc.client.IStorageGrpcClient storage;
    void setStorage(com.techmap.roadmap.grpc.client.IStorageGrpcClient storage) { this.storage = storage; }

    static final long VIDEO_MAX_BYTES = 50L * 1024 * 1024;
    static final long VIDEO_MAX_MILLIS = 60_000L;
    private static final java.util.regex.Pattern FILE_ID = java.util.regex.Pattern.compile("^[0-9a-fA-F]{24}$");

    /** Checks a clip against storage (design D3). Nothing the client says about type, size or length is trusted. */
    private CommunityVideo validVideo(String fileId, String authorId) {
        String id = fileId.trim().toLowerCase();
        if (!FILE_ID.matcher(id).matches()) throw new AppException(ErrorCode.COMMUNITY_VIDEO_INVALID, "NOT_FOUND");
        var info = storage == null ? null : storage.getFileInfo(id);
        if (info == null) throw new AppException(ErrorCode.COMMUNITY_VIDEO_INVALID, "UNREADABLE");
        if (!info.found()) throw new AppException(ErrorCode.COMMUNITY_VIDEO_INVALID, "NOT_FOUND");
        if (!Objects.equals(authorId, info.ownerId())) throw new AppException(ErrorCode.COMMUNITY_VIDEO_INVALID, "NOT_OWNER");
        if (!"video/mp4".equalsIgnoreCase(info.contentType())) throw new AppException(ErrorCode.COMMUNITY_VIDEO_INVALID, "UNSUPPORTED_TYPE");
        if (info.size() <= 0 || info.size() > VIDEO_MAX_BYTES) throw new AppException(ErrorCode.COMMUNITY_VIDEO_INVALID, "TOO_LARGE");
        if (info.videoDurationMillis() <= 0) throw new AppException(ErrorCode.COMMUNITY_VIDEO_INVALID, "UNREADABLE");
        if (info.videoDurationMillis() > VIDEO_MAX_MILLIS) throw new AppException(ErrorCode.COMMUNITY_VIDEO_INVALID, "TOO_LONG");
        return CommunityVideo.of(id, "video/mp4", info.size(), info.videoDurationMillis());
    }
    private static String clipId(CommunityVideo video) { return video == null ? null : video.getFileId(); }
    /** Absent keeps {@code base}, blank removes, the id already on {@code base} keeps it, any other id is validated. */
    private CommunityVideo requestedVideo(String requested, CommunityVideo base, String authorId) {
        if (requested == null) return base;
        if (requested.isBlank()) return null;
        if (base != null && requested.trim().equalsIgnoreCase(base.getFileId())) return base;
        return validVideo(requested, authorId);
    }
    private CommunityBodyFormat format(CommunityBodyFormat value) { return value == null ? CommunityBodyFormat.PLAIN : value; }
    private String body(String value, CommunityBodyFormat format) {
        return format(format) == CommunityBodyFormat.HTML ? sanitizer.sanitize(value) : plainBody(value);
    }
    private String plainBody(String value) {
        text(value,10000);
        return value;
    }
    private String replyBody(String value, CommunityBodyFormat format) {
        return format(format) == CommunityBodyFormat.HTML ? sanitizer.sanitizeReply(value) : text(value,5000);
    }

    private String reader() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken
                ? null : AuthenticationUtil.getUserIdFromToken();
    }
    private String writer() {
        String id = reader();
        if (id == null) throw new AppException(ErrorCode.UNAUTHENTICATED);
        return id;
    }
    private void contributor() {
        writer();
        if (!AuthenticationUtil.hasRole("STUDENT") && !AuthenticationUtil.hasRole("TEACHER"))
            throw new AppException(ErrorCode.FORBIDDEN);
    }
    /** Taken from the token on the server; never from the request. */
    private CommunityAuthorRole role() {
        return AuthenticationUtil.hasRole("TEACHER") ? CommunityAuthorRole.TEACHER : CommunityAuthorRole.STUDENT;
    }
    private void owner(String author) {
        if (!Objects.equals(author, writer())) throw new AppException(ErrorCode.FORBIDDEN);
    }
    private String text(String value, int max) {
        if (value == null || value.trim().isEmpty() || value.length() > max)
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        return value.trim();
    }
    private String sourceId(String id) { return id == null || id.isBlank() ? null : id.trim(); }
    private void validateSource(String id) {
        if (id != null && roadmaps.findByIdAndScopeAndIsDeletedFalse(id, EAccessStatusRoadmap.PUBLIC).isEmpty())
            throw new AppException(ErrorCode.ROADMAP_NOT_EXISTED);
    }
    private SourceView source(String id) {
        if (id == null) return null;
        return roadmaps.findByIdAndScopeAndIsDeletedFalse(id, EAccessStatusRoadmap.PUBLIC)
                .map(r -> new SourceView(id, "AVAILABLE", r.getName(), r.getDescription()))
                .orElseGet(() -> new SourceView(id, "UNAVAILABLE", null, null));
    }
    private CommunityTopic topic(String id) {
        return topics.findByIdAndDeletedFalse(id).orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));
    }
    private AppException notFound() { return new AppException(ErrorCode.RESOURCE_NOT_FOUND); }
    private AppException invalid() { return new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
    /** Any not-deleted post, whatever its review state. Callers add the visibility rule they need. */
    private CommunityPost postRaw(String id) {
        return posts.findByIdAndDeletedFalse(id).orElseThrow(this::notFound);
    }
    /** A post the current reader may open: approved and not hidden, or their own, or any for an admin. */
    private CommunityPost readable(String id) {
        var p = postRaw(id);
        if (!mine(p.getAuthorId()) && !AuthenticationUtil.hasRole("ADMIN") && (!p.approved() || p.hiddenByModerator()))
            throw notFound();
        return p;
    }
    /** A post that accepts likes, replies, quotes, accepted answers and reports: approved and not hidden. */
    private CommunityPost interactable(String id) {
        var p = postRaw(id);
        if (!p.approved() || p.hiddenByModerator()) throw notFound();
        return p;
    }
    private CommunityReply replyRaw(String id) {
        var reply = replies.findByIdAndDeletedFalse(id).orElseThrow(this::notFound);
        postRaw(reply.getPostId());
        return reply;
    }
    private boolean mine(String authorId) {
        String userId = reader();
        return userId != null && Objects.equals(authorId, userId);
    }

    // ---- views ----
    private Set<String> liked(CommunityTargetType type, Collection<String> ids) {
        String user = reader();
        if (user == null || ids.isEmpty()) return Set.of();
        return reactions.findByTargetTypeAndUserIdAndTargetIdIn(type, user, ids).stream()
                .map(CommunityReaction::getTargetId).collect(Collectors.toSet());
    }
    private PostView view(CommunityPost p) {
        return view(p, topics.findByIdAndDeletedFalse(p.getTopicId()).map(CommunityTopic::getName).orElse(null),
                liked(CommunityTargetType.POST, List.of(String.valueOf(p.getId()))), null);
    }
    private PostView view(CommunityPost p, String topicName, Set<String> likedIds, ReplyView accepted) {
        boolean owner = mine(p.getAuthorId());
        var revision = owner ? p.getPendingRevision() : null;
        var pending = revision == null ? null : new PendingRevisionView(revision.getTitle(), revision.getBody(),
                format(revision.getBodyFormat()), revision.getSourceRoadmapId(), revision.getSubmittedAt(),
                revision.getStatus(), revision.getRejectionReason(), VideoView.of(revision.getVideo()),
                Boolean.TRUE.equals(revision.getVideoChanged()));
        var status = p.getModerationStatus() == null ? CommunityModerationStatus.APPROVED : p.getModerationStatus();
        return new PostView(p.getId(), p.getTopicId(), p.getPostType(), p.getTitle(), p.getBody(),
                p.getAuthorId(), p.getAuthorName(), p.getReplyCount(), p.getCreatedAt(), p.getUpdatedAt(),
                source(p.getSourceRoadmapId()), owner, topicName, format(p.getBodyFormat()),
                p.getLikeCount(), likedIds.contains(p.getId()), p.getAuthorRole(), p.getAcceptedReplyId(),
                p.getPostType() == CommunityPostType.QUESTION && p.getAcceptedReplyId() != null,
                p.hiddenByModerator(), status, owner ? p.getRejectionReason() : null, pending, accepted, VideoView.of(p.getVideo()));
    }
    private PageResponse<PostView> postPage(Page<CommunityPost> values) {
        var names = new HashMap<String,String>();
        topics.findAllById(values.getContent().stream().map(CommunityPost::getTopicId)
                .filter(Objects::nonNull).distinct().toList()).forEach(t -> {
            if (!Boolean.TRUE.equals(t.getDeleted())) names.put(t.getId(), t.getName());
        });
        var likedIds = liked(CommunityTargetType.POST, values.getContent().stream().map(CommunityPost::getId).toList());
        return page(values, p -> view(p, names.get(p.getTopicId()), likedIds, null));
    }
    private String excerpt(CommunityReply r) {
        String raw = r.getBody() == null ? "" : r.getBody();
        String plain = format(r.getBodyFormat()) == CommunityBodyFormat.HTML ? Jsoup.parse(raw).text() : raw;
        plain = plain.replaceAll("\\s+", " ").trim();
        return plain.length() > EXCERPT_MAX ? plain.substring(0, EXCERPT_MAX) : plain;
    }
    private Map<String,QuoteView> quotes(List<CommunityReply> values) {
        var ids = values.stream().map(CommunityReply::getQuotedReplyId).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Map.of();
        var found = new HashMap<String,CommunityReply>();
        replies.findAllById(ids).forEach(r -> found.put(r.getId(), r));
        var result = new HashMap<String,QuoteView>();
        for (var reply : values) {
            String id = reply.getQuotedReplyId();
            if (id == null) continue;
            var original = found.get(id);
            boolean available = original != null && !Boolean.TRUE.equals(original.getDeleted())
                    && !original.hiddenByModerator() && Objects.equals(original.getPostId(), reply.getPostId());
            result.put(reply.getId(), available
                    ? new QuoteView(id, original.getAuthorName(), excerpt(original), true)
                    : new QuoteView(id, null, null, false));
        }
        return result;
    }
    private ReplyView view(CommunityReply r, boolean liked, QuoteView quote) {
        boolean owner = mine(r.getAuthorId()), hidden = r.hiddenByModerator(), masked = hidden && !owner;
        return new ReplyView(r.getId(), r.getPostId(), masked ? null : r.getAuthorId(), masked ? null : r.getAuthorName(),
                masked ? null : r.getBody(), r.getCreatedAt(), r.getUpdatedAt(), owner, r.getLikeCount(), liked,
                masked ? null : r.getAuthorRole(), format(r.getBodyFormat()), masked ? null : quote, hidden);
    }
    private List<ReplyView> replyViews(List<CommunityReply> values) {
        var likedIds = liked(CommunityTargetType.REPLY, values.stream().map(CommunityReply::getId).toList());
        var quoteById = quotes(values);
        return values.stream().map(r -> view(r, likedIds.contains(r.getId()), quoteById.get(r.getId()))).toList();
    }
    private ReplyView view(CommunityReply r) { return replyViews(List.of(r)).getFirst(); }
    private <T,R> PageResponse<R> page(Page<T> values, Function<T,R> mapper) {
        return PageResponse.<R>builder().currentPage(values.getNumber()+1).pageSize(values.getSize())
                .totalElements(values.getTotalElements()).totalPages(values.getTotalPages())
                .data(values.getContent().stream().map(mapper).toList()).build();
    }

    // ---- topics ----
    public List<TopicView> listTopics() {
        return topics.findByDeletedFalseOrderByNameAsc().stream().map(t -> new TopicView(t.getId(),t.getName(),t.getDescription())).toList();
    }
    public TopicView createTopic(TopicRequest request) {
        String user = writer();
        if (!AuthenticationUtil.hasRole("TEACHER")) throw new AppException(ErrorCode.FORBIDDEN);
        var topic = new CommunityTopic(); topic.setName(text(request.name(),100));
        if (request.description()!=null && request.description().length()>500) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        topic.setDescription(request.description()==null ? null : request.description().trim()); topic.setCreatedBy(user);
        topic = topics.save(topic);
        return new TopicView(topic.getId(),topic.getName(),topic.getDescription());
    }

    // ---- posts ----
    /** New posts wait for an admin; only the author sees them until then. */
    public PostView createPost(String topicId, PostRequest request) {
        contributor(); topic(topicId);
        if(request.postType()==null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var p = new CommunityPost(); p.setTopicId(topicId); p.setPostType(request.postType());
        p.setAuthorId(writer()); p.setAuthorName(AuthenticationUtil.getUserNameFromToken()); p.setAuthorRole(role());
        p.setBody(body(request.body(),request.bodyFormat())); p.setBodyFormat(format(request.bodyFormat()));
        p.setVideo(requestedVideo(request.videoFileId(), null, p.getAuthorId()));
        p.setModerationStatus(CommunityModerationStatus.PENDING); p.setSubmittedAt(LocalDateTime.now());
        fill(p,request.title(),request.sourceRoadmapId());
        p.setSearchText(CommunitySearchText.of(p.getTitle(), p.getBody(), p.getBodyFormat()));
        p.setMediaFileIds(CommunityMedia.fileIds(p.getBody(), p.getBodyFormat(), clipId(p.getVideo())));
        return view(posts.save(p));
    }
    private void fill(CommunityPost p, String title, String source) {
        String id=sourceId(source); validateSource(id); p.setTitle(text(title,200)); p.setSourceRoadmapId(id);
    }
    public PostView readPost(String id) {
        var p = readable(id);
        ReplyView accepted = null;
        if (p.getAcceptedReplyId() != null) {
            accepted = replies.findByIdAndDeletedFalse(p.getAcceptedReplyId())
                    .filter(r -> !r.hiddenByModerator() && Objects.equals(r.getPostId(), id)).map(this::view).orElse(null);
        }
        return view(p, topics.findByIdAndDeletedFalse(p.getTopicId()).map(CommunityTopic::getName).orElse(null),
                liked(CommunityTargetType.POST, List.of(p.getId())), accepted);
    }
    /** Approved, not hidden, not deleted. Documents from before the review flow have no status and count as approved. */
    static Criteria publicPosts() {
        return Criteria.where("deleted").is(false).and("hidden").ne(true)
                .and("moderationStatus").in(CommunityModerationStatus.APPROVED, null);
    }
    public PageResponse<PostView> feed(String topicId, CommunityPostType type, String sort, int page, int size) {
        return feed(topicId, type, sort, null, page, size);
    }
    /** Public feed; {@code q} (2 to 100 chars) keeps posts whose normalised title/body contain every term. */
    public PageResponse<PostView> feed(String topicId, CommunityPostType type, String sort, String q, int page, int size) {
        if (sort == null || sort.isEmpty()) sort = "recent";
        if (!sort.equals("recent") && !sort.equals("replies"))
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var criteria = publicPosts();
        if (topicId != null && !topicId.isEmpty()) {
            topic(topicId);
            criteria.and("topicId").is(topicId);
        }
        if (type != null) criteria.and("postType").is(type);
        if (q != null) {
            String trimmed = q.trim();
            if (!trimmed.isEmpty()) {
                if (trimmed.length() < CommunitySearchText.MIN_QUERY || trimmed.length() > CommunitySearchText.MAX_QUERY)
                    throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
                var terms = CommunitySearchText.terms(trimmed);
                // A query that normalises to nothing (only combining marks) must not match every post.
                if (terms.isEmpty()) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
                criteria.andOperator(terms.stream()
                        .map(term -> Criteria.where("searchText").regex(java.util.regex.Pattern.quote(term)))
                        .toArray(Criteria[]::new));
            }
        }
        var order = Sort.by(Sort.Direction.DESC, "createdAt", "id");
        if (sort.equals("replies")) order = Sort.by(Sort.Direction.DESC, "replyCount").and(order);
        return queryPosts(criteria, PageRequest.of(Math.max(1, page)-1, Math.max(1, Math.min(50, size)), order));
    }
    private PageResponse<PostView> queryPosts(Criteria criteria, Pageable pageable) {
        long total = mongo.count(Query.query(criteria), CommunityPost.class);
        var values = mongo.find(Query.query(criteria).with(pageable), CommunityPost.class);
        return postPage(new PageImpl<>(values, pageable, total));
    }
    public PageResponse<PostView> listPosts(String topicId, CommunityPostType type, int page, int size) {
        topic(topicId);
        return feed(topicId, type, "recent", page, size);
    }
    /** The author's own posts in every review state, newest first. */
    public PageResponse<PostView> myPosts(String status, int page, int size) {
        String user = writer();
        var criteria = Criteria.where("deleted").is(false).and("authorId").is(user);
        if (status != null && !status.isEmpty()) {
            switch (status) {
                case "PENDING" -> criteria.orOperator(Criteria.where("moderationStatus").is(CommunityModerationStatus.PENDING),
                        Criteria.where("pendingRevision.status").is(CommunityModerationStatus.PENDING));
                case "REJECTED" -> criteria.orOperator(Criteria.where("moderationStatus").is(CommunityModerationStatus.REJECTED),
                        Criteria.where("pendingRevision.status").is(CommunityModerationStatus.REJECTED));
                case "APPROVED" -> criteria.and("moderationStatus").in(CommunityModerationStatus.APPROVED, null);
                default -> throw invalid();
            }
        }
        return queryPosts(criteria, PageRequest.of(Math.max(1, page)-1, Math.max(1, Math.min(50, size)),
                Sort.by(Sort.Direction.DESC, "createdAt", "id")));
    }
    /**
     * Editing an approved post stores a pending revision and keeps what readers see; editing a post that is still
     * pending or was rejected rewrites it and sends it back to the queue.
     */
    public PostView editPost(String id, EditPostRequest request) {
        var p=postRaw(id); owner(p.getAuthorId());
        var existingRevision = p.approved() ? p.getPendingRevision() : null;
        String current = existingRevision != null ? existingRevision.getSourceRoadmapId() : p.getSourceRoadmapId();
        String nextSource = request.sourceRoadmapId() == null ? current : sourceId(request.sourceRoadmapId());
        if (!Objects.equals(nextSource, current)) validateSource(nextSource);
        String title = text(request.title(),200), body = body(request.body(),request.bodyFormat());
        CommunityVideo base = existingRevision != null ? existingRevision.getVideo() : p.getVideo();
        CommunityVideo video = requestedVideo(request.videoFileId(), base, p.getAuthorId());
        var now = LocalDateTime.now();
        Update update;
        if (p.approved()) {
            var revision = new CommunityPendingRevision();
            revision.setTitle(title); revision.setBody(body); revision.setBodyFormat(format(request.bodyFormat()));
            revision.setSourceRoadmapId(nextSource); revision.setSubmittedAt(now);
            revision.setVideo(video);
            revision.setVideoChanged(!Objects.equals(clipId(video), clipId(p.getVideo())));
            revision.setMediaFileIds(CommunityMedia.fileIds(body, format(request.bodyFormat()), clipId(video)));
            revision.setStatus(CommunityModerationStatus.PENDING);
            update = new Update().set("pending_revision", revision);
        } else {
            update = new Update().set("title",title).set("body",body).set("body_format",format(request.bodyFormat()))
                    .set("source_roadmap_id",nextSource).set("updated_at",now)
                    .set("search_text", CommunitySearchText.of(title, body, format(request.bodyFormat())))
                    .set("media_file_ids", CommunityMedia.fileIds(body, format(request.bodyFormat()), clipId(video)))
                    .set("moderation_status",CommunityModerationStatus.PENDING).set("submitted_at",now)
                    .unset("rejection_reason").unset("reviewed_by").unset("reviewed_at");
            if (video == null) update.unset("video"); else update.set("video", video);
        }
        mongo.updateFirst(Query.query(Criteria.where("id").is(id).and("deleted").is(false)), update, CommunityPost.class);
        return readPost(id);
    }
    public void deletePost(String id) {
        var p=postRaw(id); owner(p.getAuthorId());
        mongo.updateFirst(Query.query(Criteria.where("id").is(id).and("deleted").is(false)),
                new Update().set("deleted",true).set("deleted_at",LocalDateTime.now()).set("deleted_by",writer()),
                CommunityPost.class);
    }

    // ---- replies ----
    public PageResponse<ReplyView> listReplies(String postId, String sort, int page, int size) {
        readable(postId);
        if (sort == null || sort.isEmpty()) sort = "oldest";
        var order = switch (sort) {
            case "oldest" -> Sort.by(Sort.Direction.ASC, "createdAt", "id");
            case "newest" -> Sort.by(Sort.Direction.DESC, "createdAt", "id");
            case "liked" -> Sort.by(Sort.Direction.DESC, "likeCount").and(Sort.by(Sort.Direction.ASC, "createdAt", "id"));
            default -> throw invalid();
        };
        var pageable = PageRequest.of(Math.max(1, page)-1, Math.max(1, Math.min(50, size)), order);
        var criteria = Criteria.where("postId").is(postId).and("deleted").is(false);
        long total = mongo.count(Query.query(criteria), CommunityReply.class);
        var values = mongo.find(Query.query(criteria).with(pageable), CommunityReply.class);
        var views = replyViews(values);
        return PageResponse.<ReplyView>builder().currentPage(pageable.getPageNumber()+1).pageSize(pageable.getPageSize())
                .totalElements(total).totalPages((int) Math.ceil(total / (double) pageable.getPageSize())).data(views).build();
    }
    public ReplyView createReply(String postId, ReplyRequest request) {
        contributor(); var parentPost = interactable(postId);
        var format = format(request.bodyFormat());
        var r=new CommunityReply(); r.setPostId(postId); r.setBody(replyBody(request.body(), format)); r.setBodyFormat(format);
        CommunityReply quotedReply = null;
        if (request.quotedReplyId() != null && !request.quotedReplyId().isBlank()) {
            var quoted = replies.findByIdAndDeletedFalse(request.quotedReplyId().trim()).orElseThrow(this::invalid);
            if (!Objects.equals(quoted.getPostId(), postId) || quoted.hiddenByModerator()) throw invalid();
            r.setQuotedReplyId(quoted.getId());
            quotedReply = quoted;
        }
        r.setAuthorId(writer()); r.setAuthorName(AuthenticationUtil.getUserNameFromToken()); r.setAuthorRole(role());
        r.setMediaFileIds(CommunityMedia.fileIds(r.getBody(), r.getBodyFormat()));
        r=replies.save(r);
        increment(postId,1);
        if (notifier != null) notifier.replyCreated(parentPost, r, quotedReply);
        return view(r);
    }
    private void increment(String postId,int delta) {
        mongo.updateFirst(Query.query(Criteria.where("id").is(postId).and("deleted").is(false)),
                new Update().inc("reply_count",delta),CommunityPost.class);
    }
    public ReplyView editReply(String id,ReplyRequest request) {
        var r=replyRaw(id); owner(r.getAuthorId());
        var format = request.bodyFormat() != null ? request.bodyFormat() : format(r.getBodyFormat());
        String body = replyBody(request.body(), format);
        var now = LocalDateTime.now();
        mongo.updateFirst(Query.query(Criteria.where("id").is(id).and("deleted").is(false)),
                new Update().set("body",body).set("body_format",format).set("updated_at",now)
                        .set("media_file_ids", CommunityMedia.fileIds(body, format)), CommunityReply.class);
        r.setBody(body); r.setBodyFormat(format); r.setUpdatedAt(now);
        return view(r);
    }
    public void deleteReply(String id) {
        var r=replyRaw(id); owner(r.getAuthorId());
        var result=mongo.updateFirst(Query.query(Criteria.where("id").is(id).and("deleted").is(false)),
                new Update().set("deleted",true).set("deleted_at",LocalDateTime.now()).set("deleted_by",writer()),CommunityReply.class);
        if(result.getModifiedCount()>0) {
            if (!r.hiddenByModerator()) increment(r.getPostId(),-1);
            clearAccepted(r.getPostId(), id);
        }
    }
    /** Drops the accepted answer only when it is still the reply that went away. */
    void clearAccepted(String postId, String replyId) {
        mongo.updateFirst(Query.query(Criteria.where("id").is(postId).and("acceptedReplyId").is(replyId)),
                new Update().unset("accepted_reply_id"), CommunityPost.class);
    }

    // ---- likes ----
    public LikeView like(CommunityTargetType type, String id) { return setLike(type, id, true); }
    public LikeView unlike(CommunityTargetType type, String id) { return setLike(type, id, false); }
    private LikeView setLike(CommunityTargetType type, String id, boolean on) {
        contributor(); String user = writer();
        String postId = id;
        if (type == CommunityTargetType.POST) interactable(id);
        else {
            var reply = replies.findByIdAndDeletedFalse(id).orElseThrow(this::notFound);
            if (reply.hiddenByModerator()) throw notFound();
            interactable(reply.getPostId());
            postId = reply.getPostId();
        }
        boolean exists = reactions.existsByTargetTypeAndTargetIdAndUserId(type, id, user);
        if (on && !exists) {
            var reaction = new CommunityReaction();
            reaction.setTargetType(type); reaction.setTargetId(id); reaction.setPostId(postId);
            reaction.setUserId(user); reaction.setCreatedAt(LocalDateTime.now());
            try { reactions.insert(reaction); adjustLikes(type, id, 1); } catch (DuplicateKeyException ignored) { }
        } else if (!on && exists && reactions.deleteByTargetTypeAndTargetIdAndUserId(type, id, user) > 0) {
            adjustLikes(type, id, -1);
        }
        long count = type == CommunityTargetType.POST
                ? posts.findByIdAndDeletedFalse(id).map(CommunityPost::getLikeCount).orElse(0L)
                : replies.findByIdAndDeletedFalse(id).map(CommunityReply::getLikeCount).orElse(0L);
        return new LikeView(count, on);
    }
    private void adjustLikes(CommunityTargetType type, String id, int delta) {
        var query = Query.query(Criteria.where("id").is(id));
        if (delta < 0) query.addCriteria(Criteria.where("like_count").gt(0));
        mongo.updateFirst(query, new Update().inc("like_count", delta),
                type == CommunityTargetType.POST ? CommunityPost.class : CommunityReply.class);
    }

    // ---- accepted answer ----
    public PostView acceptReply(String postId, String replyId) {
        var p = interactable(postId); owner(p.getAuthorId());
        if (p.getPostType() != CommunityPostType.QUESTION) throw invalid();
        var reply = replies.findByIdAndDeletedFalse(replyId).orElseThrow(this::invalid);
        if (!Objects.equals(reply.getPostId(), postId) || reply.hiddenByModerator()) throw invalid();
        mongo.updateFirst(Query.query(Criteria.where("id").is(postId).and("deleted").is(false)),
                new Update().set("accepted_reply_id", replyId), CommunityPost.class);
        if (notifier != null) notifier.accepted(p, reply);
        return readPost(postId);
    }
    public PostView unacceptReply(String postId) {
        var p = interactable(postId); owner(p.getAuthorId());
        mongo.updateFirst(Query.query(Criteria.where("id").is(postId).and("deleted").is(false)),
                new Update().unset("accepted_reply_id"), CommunityPost.class);
        return readPost(postId);
    }
}
