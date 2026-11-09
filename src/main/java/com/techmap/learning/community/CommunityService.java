package com.techmap.learning.community;

import static com.techmap.learning.community.CommunityDtos.*;
import com.techmap.learning.entity.BaseModel;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CommunityService {
    private final CommunityTopicRepository topics;
    private final CommunityPostRepository posts;
    private final CommunityReplyRepository replies;
    private final RoadMapRepository roadmaps;
    private final MongoTemplate mongo;
    private final CommunityHtmlSanitizer sanitizer = new CommunityHtmlSanitizer();
    private CommunityBodyFormat format(CommunityBodyFormat value) { return value == null ? CommunityBodyFormat.PLAIN : value; }
    private String body(String value, CommunityBodyFormat format) {
        return format(format) == CommunityBodyFormat.HTML ? sanitizer.sanitize(value) : plainBody(value);
    }
    private String plainBody(String value) {
        text(value,10000);
        return value;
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
    private CommunityPost post(String id) {
        return posts.findByIdAndDeletedFalse(id).orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));
    }
    private CommunityReply reply(String id) {
        var reply = replies.findByIdAndDeletedFalse(id).orElseThrow(() -> new AppException(ErrorCode.RESOURCE_NOT_FOUND));
        post(reply.getPostId());
        return reply;
    }
    private boolean mine(String authorId) {
        String userId = reader();
        return userId != null && Objects.equals(authorId, userId);
    }
    private PostView view(CommunityPost p) {
        return view(p, topics.findByIdAndDeletedFalse(p.getTopicId()).map(CommunityTopic::getName).orElse(null));
    }
    private PostView view(CommunityPost p, String topicName) {
        return new PostView(p.getId(), p.getTopicId(), p.getPostType(), p.getTitle(), p.getBody(),
                p.getAuthorId(), p.getAuthorName(), p.getReplyCount(), p.getCreatedAt(), p.getUpdatedAt(),
                source(p.getSourceRoadmapId()), mine(p.getAuthorId()), topicName, format(p.getBodyFormat()));
    }
    private PageResponse<PostView> postPage(Page<CommunityPost> values) {
        var names = new java.util.HashMap<String,String>();
        topics.findAllById(values.getContent().stream().map(CommunityPost::getTopicId)
                .filter(Objects::nonNull).distinct().toList()).forEach(t -> {
            if (!Boolean.TRUE.equals(t.getDeleted())) names.put(t.getId(), t.getName());
        });
        return page(values, p -> view(p, names.get(p.getTopicId())));
    }
    private ReplyView view(CommunityReply r) {
        return new ReplyView(r.getId(), r.getPostId(), r.getAuthorId(), r.getAuthorName(), r.getBody(),
                r.getCreatedAt(), r.getUpdatedAt(), mine(r.getAuthorId()));
    }
    private Pageable paging(int page, int size, Sort.Direction direction) {
        return PageRequest.of(Math.max(1, page)-1, Math.max(1, Math.min(50,size)), Sort.by(direction,"createdAt").and(Sort.by(direction,"id")));
    }
    private <T,R> PageResponse<R> page(Page<T> values, Function<T,R> mapper) {
        return PageResponse.<R>builder().currentPage(values.getNumber()+1).pageSize(values.getSize())
                .totalElements(values.getTotalElements()).totalPages(values.getTotalPages())
                .data(values.getContent().stream().map(mapper).toList()).build();
    }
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
    public PostView createPost(String topicId, PostRequest request) {
        contributor(); topic(topicId);
        if(request.postType()==null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var p = new CommunityPost(); p.setTopicId(topicId); p.setPostType(request.postType());
        p.setAuthorId(writer()); p.setAuthorName(AuthenticationUtil.getUserNameFromToken());
        p.setBody(body(request.body(),request.bodyFormat())); p.setBodyFormat(format(request.bodyFormat()));
        fill(p,request.title(),request.sourceRoadmapId()); return view(posts.save(p));
    }
    private void fill(CommunityPost p, String title, String source) {
        String id=sourceId(source); validateSource(id); p.setTitle(text(title,200)); p.setSourceRoadmapId(id);
    }
    public PostView readPost(String id) { return view(post(id)); }
    public PageResponse<PostView> feed(String topicId, CommunityPostType type, String sort, int page, int size) {
        if (sort == null || sort.isEmpty()) sort = "recent";
        if (!sort.equals("recent") && !sort.equals("replies"))
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var criteria = Criteria.where("deleted").is(false);
        if (topicId != null && !topicId.isEmpty()) {
            topic(topicId);
            criteria.and("topicId").is(topicId);
        }
        if (type != null) criteria.and("postType").is(type);
        var order = Sort.by(Sort.Direction.DESC, "createdAt", "id");
        if (sort.equals("replies")) order = Sort.by(Sort.Direction.DESC, "replyCount").and(order);
        var pageable = PageRequest.of(Math.max(1, page)-1, Math.max(1, Math.min(50, size)), order);
        long total = mongo.count(Query.query(criteria), CommunityPost.class);
        var values = mongo.find(Query.query(criteria).with(pageable), CommunityPost.class);
        return postPage(new PageImpl<>(values, pageable, total));
    }
    public PageResponse<PostView> listPosts(String topicId, CommunityPostType type, int page, int size) {
        topic(topicId); var pageable=paging(page,size,Sort.Direction.DESC);
        return postPage(type==null ? posts.findByTopicIdAndDeletedFalse(topicId,pageable)
                : posts.findByTopicIdAndPostTypeAndDeletedFalse(topicId,type,pageable));
    }
    public PostView editPost(String id, EditPostRequest request) {
        var p=post(id); owner(p.getAuthorId());
        String nextSource = request.sourceRoadmapId() == null ? p.getSourceRoadmapId() : sourceId(request.sourceRoadmapId());
        if (!Objects.equals(nextSource, p.getSourceRoadmapId())) validateSource(nextSource);
        String title = text(request.title(),200), body = body(request.body(),request.bodyFormat());
        var updatedAt = LocalDateTime.now();
        mongo.updateFirst(Query.query(Criteria.where("id").is(id).and("deleted").is(false)),
                new Update().set("title",title).set("body",body).set("body_format",format(request.bodyFormat())).set("source_roadmap_id",nextSource)
                        .set("updated_at",updatedAt), CommunityPost.class);
        return readPost(id);
    }
    public void deletePost(String id) {
        var p=post(id); owner(p.getAuthorId());
        mongo.updateFirst(Query.query(Criteria.where("id").is(id).and("deleted").is(false)),
                new Update().set("deleted",true).set("deleted_at",LocalDateTime.now()).set("deleted_by",writer()),
                CommunityPost.class);
    }
    public PageResponse<ReplyView> listReplies(String postId,int page,int size) {
        post(postId); return page(replies.findByPostIdAndDeletedFalse(postId,paging(page,size,Sort.Direction.ASC)),this::view);
    }
    public ReplyView createReply(String postId, ReplyRequest request) {
        contributor(); post(postId); var r=new CommunityReply(); r.setPostId(postId); r.setBody(text(request.body(),5000));
        r.setAuthorId(writer()); r.setAuthorName(AuthenticationUtil.getUserNameFromToken()); r=replies.save(r);
        increment(postId,1); return view(r);
    }
    private void increment(String postId,int delta) {
        mongo.updateFirst(Query.query(Criteria.where("id").is(postId).and("deleted").is(false)),
                new Update().inc("reply_count",delta),CommunityPost.class);
    }
    public ReplyView editReply(String id,ReplyRequest request) {
        var r=reply(id); owner(r.getAuthorId()); r.setBody(text(request.body(),5000)); return view(replies.save(r));
    }
    public void deleteReply(String id) {
        var r=reply(id); owner(r.getAuthorId());
        var result=mongo.updateFirst(Query.query(Criteria.where("id").is(id).and("deleted").is(false)),
                new Update().set("deleted",true).set("deleted_at",LocalDateTime.now()).set("deleted_by",writer()),CommunityReply.class);
        if(result.getModifiedCount()>0) increment(r.getPostId(),-1);
    }
}
