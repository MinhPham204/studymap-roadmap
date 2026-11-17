package com.techmap.learning.community;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.techmap.learning.community.CommunityDtos.*;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.shared.exception.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.data.domain.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class CommunityServiceTest {
    CommunityTopicRepository topics=mock(CommunityTopicRepository.class);
    CommunityPostRepository posts=mock(CommunityPostRepository.class);
    CommunityReplyRepository replies=mock(CommunityReplyRepository.class);
    RoadMapRepository roadmaps=mock(RoadMapRepository.class);
    MongoTemplate mongo=mock(MongoTemplate.class);
    CommunityService service=new CommunityService(topics,posts,replies,roadmaps,mongo,mock(CommunityReactionRepository.class));
    CommunityPost post;
    void login(String id,String role) { SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(id,"",List.of(new SimpleGrantedAuthority("ROLE_"+role)))); }
    @BeforeEach void setup() {
        login("student","STUDENT");
        var topic=new CommunityTopic(); topic.setId("topic");
        when(topics.findByIdAndDeletedFalse("topic")).thenReturn(Optional.of(topic));
        when(posts.save(any())).thenAnswer(i -> { CommunityPost p=i.getArgument(0);p.setId("post");return p; });
        when(replies.save(any())).thenAnswer(i -> { CommunityReply r=i.getArgument(0);r.setId("reply");return r; });
        when(mongo.updateFirst(any(Query.class),any(Update.class),eq(CommunityPost.class))).thenAnswer(i -> {
            var fields=(org.bson.Document)((Update)i.getArgument(1)).getUpdateObject().get("$set");
            if(fields!=null) {
                if(fields.containsKey("title")) post.setTitle(fields.getString("title"));
                if(fields.containsKey("body")) post.setBody(fields.getString("body"));
                if(fields.containsKey("body_format")) post.setBodyFormat((CommunityBodyFormat)fields.get("body_format"));
                if(fields.containsKey("source_roadmap_id")) post.setSourceRoadmapId(fields.getString("source_roadmap_id"));
                if(fields.containsKey("deleted")) { post.setDeleted(fields.getBoolean("deleted")); post.setDeletedBy(fields.getString("deleted_by")); }
            }
            return com.mongodb.client.result.UpdateResult.acknowledged(1,1L,null);
        });
        post=new CommunityPost(); post.setId("post");post.setAuthorId("student");post.setTopicId("topic");
        when(posts.findByIdAndDeletedFalse("post")).thenAnswer(i -> Boolean.TRUE.equals(post.getDeleted()) ? Optional.empty() : Optional.of(post));
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    @Test void htmlCreateSanitizedBeforeSave() {
        String raw="<p>Safe</p><img src=x onerror=alert(1)><script>alert(1)</script>";
        service.createPost("topic",new PostRequest(CommunityPostType.POST,"Title",raw,null,CommunityBodyFormat.HTML));
        var captured=org.mockito.ArgumentCaptor.forClass(CommunityPost.class);verify(posts).save(captured.capture());
        assertEquals("<p>Safe</p>",captured.getValue().getBody());
        assertEquals(CommunityBodyFormat.HTML,captured.getValue().getBodyFormat());
    }
    @Test void htmlEditSanitizedBeforePartialUpdate() { post.setModerationStatus(CommunityModerationStatus.PENDING);
        service.editPost("post",new EditPostRequest("Title","<p>Safe</p><script>bad()</script>",null,CommunityBodyFormat.HTML));
        var captured=org.mockito.ArgumentCaptor.forClass(Update.class);verify(mongo).updateFirst(any(Query.class),captured.capture(),eq(CommunityPost.class));
        var fields=(org.bson.Document)captured.getValue().getUpdateObject().get("$set");
        assertEquals("<p>Safe</p>",fields.getString("body"));assertEquals(CommunityBodyFormat.HTML,fields.get("body_format"));
        assertFalse(fields.containsKey("reply_count"));verify(posts,never()).save(any());
    }
    @Test void plainBodyIsNotHtmlSanitizedAndMissingFormatDefaultsPlain() {
        String raw=" <script>alert(1)</script><strong>Text</strong> ";
        var result=service.createPost("topic",new PostRequest(CommunityPostType.POST,"Title",raw,null));
        assertEquals(raw,result.body());assertEquals(CommunityBodyFormat.PLAIN,result.bodyFormat());
        post.setBody(raw);assertEquals(raw,service.readPost("post").body());assertEquals(CommunityBodyFormat.PLAIN,service.readPost("post").bodyFormat());
        service.editPost("post",new EditPostRequest("Title",raw,null));assertEquals(raw,post.getBody());
    }
    @Test void unauthorizedHtmlEditNeverReachesUpdate() {
        login("other","TEACHER");error(ErrorCode.FORBIDDEN,()->service.editPost("post",new EditPostRequest("Title","<script>x</script>",null,CommunityBodyFormat.HTML)));
        verify(mongo,never()).updateFirst(any(Query.class),any(Update.class),eq(CommunityPost.class));
    }
    @Test void topicNameOnCreateReadAndEdit() {
        var topic=new CommunityTopic();topic.setId("topic");topic.setName("Current name");
        when(topics.findByIdAndDeletedFalse("topic")).thenReturn(Optional.of(topic));
        assertEquals("Current name",service.createPost("topic",new PostRequest(CommunityPostType.POST,"Title","Body",null)).topicName());
        assertEquals("Current name",service.readPost("post").topicName());
        assertEquals("Current name",service.editPost("post",new EditPostRequest("Edited","Body",null)).topicName());
        when(topics.findByIdAndDeletedFalse("topic")).thenReturn(Optional.empty());
        assertNull(service.readPost("post").topicName());
    }
    @Test void feedFiltersAndClampsWithStableReplySort() {
        when(mongo.find(any(Query.class),eq(CommunityPost.class))).thenReturn(List.of(post));
        when(mongo.count(any(Query.class),eq(CommunityPost.class))).thenReturn(1L);
        var result=service.feed("topic",CommunityPostType.QUESTION,"replies",0,500);
        assertEquals(1,result.getCurrentPage()); assertEquals(50,result.getPageSize());
        assertEquals("post",result.getData().getFirst().id());
        var query=org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(),eq(CommunityPost.class));
        assertEquals(false,query.getValue().getQueryObject().get("deleted"));
        assertEquals("topic",query.getValue().getQueryObject().get("topicId"));
        assertEquals(CommunityPostType.QUESTION,query.getValue().getQueryObject().get("postType"));
        assertEquals(List.of("replyCount","createdAt","id"),new ArrayList<>(query.getValue().getSortObject().keySet()));
    }
    @Test void feedRejectsUnknownSortAndMissingTopic() {
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID,()->service.feed(null,null,"unknown",1,20));
        error(ErrorCode.RESOURCE_NOT_FOUND,()->service.feed("missing",null,"recent",1,20));
        verify(mongo,never()).find(any(Query.class),eq(CommunityPost.class));
    }
    void error(ErrorCode code,Runnable action) { assertEquals(code,assertThrows(AppException.class,action::run).getErrorCode()); }
    @Test void questionWithoutRoadmapAndPlainText() {
        var result=service.createPost("topic",new PostRequest(CommunityPostType.QUESTION,"  Help  "," <script>alert(1)</script> ",null));
        assertEquals("Help",result.title());assertEquals(" <script>alert(1)</script> ",result.body());assertNull(result.source()); assertTrue(result.mine()); verifyNoInteractions(roadmaps);
    }
    @Test void privateSourceRejected() { error(ErrorCode.ROADMAP_NOT_EXISTED,() -> service.createPost("topic",new PostRequest(CommunityPostType.POST,"Title","Body","private")));verify(posts,never()).save(any()); }
    @Test void unavailableSourceHasNoMetadata() {
        post.setSourceRoadmapId("private");var result=service.readPost("post");assertEquals("UNAVAILABLE",result.source().status());assertNull(result.source().name());assertNull(result.source().description());
    }
    @Test void publicSourceOnlyPreview() {
        var roadmap=new com.techmap.roadmap.entity.RoadMap();roadmap.setName("Public");roadmap.setDescription("Description");
        when(roadmaps.findByIdAndScopeAndIsDeletedFalse("public",EAccessStatusRoadmap.PUBLIC)).thenReturn(Optional.of(roadmap));
        post.setSourceRoadmapId("public");assertEquals(new SourceView("public","AVAILABLE","Public","Description"),service.readPost("post").source());
    }
    @Test void teacherCannotChangeOthersPost() { login("teacher","TEACHER");error(ErrorCode.FORBIDDEN,()->service.editPost("post",new EditPostRequest("x","y",null)));error(ErrorCode.FORBIDDEN,()->service.deletePost("post")); }
    @Test void authorDeletesAndCannotRead() { service.deletePost("post");assertTrue(post.getDeleted());assertEquals("student",post.getDeletedBy());error(ErrorCode.RESOURCE_NOT_FOUND,()->service.readPost("post")); }
    @Test void missingTopic() { error(ErrorCode.RESOURCE_NOT_FOUND,()->service.createPost("missing",new PostRequest(CommunityPostType.POST,"x","y",null))); }
    @Test void blankRejected() { error(ErrorCode.METHOD_ARGUMENT_NOT_VALID,()->service.createPost("topic",new PostRequest(CommunityPostType.POST,"   ","y",null))); }
    @Test void studentCannotCreateTopic() { error(ErrorCode.FORBIDDEN,()->service.createTopic(new TopicRequest("Topic",null))); }
    @Test void teacherCreatesTopic() { login("teacher","TEACHER");when(topics.save(any())).thenAnswer(i->i.getArgument(0));assertEquals("Topic",service.createTopic(new TopicRequest(" Topic ",null)).name()); }
    @Test void paginationClamped() {
        assertEquals(50,service.listPosts("topic",null,1,500).getPageSize());
    }
    @Test void studentAndTeacherReplyWithAtomicCount() {
        assertEquals("student",service.createReply("post",new ReplyRequest("First")).authorId());login("teacher","TEACHER");assertEquals("teacher",service.createReply("post",new ReplyRequest("Second")).authorId());
        var update=org.mockito.ArgumentCaptor.forClass(Update.class);verify(mongo,times(2)).updateFirst(any(Query.class),update.capture(),eq(CommunityPost.class));
        update.getAllValues().forEach(u->assertEquals(1,((org.bson.Document)u.getUpdateObject().get("$inc")).get("reply_count")));
    }
    CommunityReply ownReply() { var r=new CommunityReply();r.setId("reply");r.setPostId("post");r.setAuthorId("student");when(replies.findByIdAndDeletedFalse("reply")).thenReturn(Optional.of(r));return r; }
    @Test void othersCannotChangeReplies() { ownReply();login("teacher","TEACHER");error(ErrorCode.FORBIDDEN,()->service.editReply("reply",new ReplyRequest("x")));error(ErrorCode.FORBIDDEN,()->service.deleteReply("reply")); }
    @Test void replyDeletionDecrementsOnce() {
        ownReply(); when(mongo.updateFirst(any(Query.class),any(Update.class),eq(CommunityReply.class))).thenReturn(com.mongodb.client.result.UpdateResult.acknowledged(1,1L,null));
        service.deleteReply("reply");var update=org.mockito.ArgumentCaptor.forClass(Update.class);verify(mongo,times(2)).updateFirst(any(Query.class),update.capture(),eq(CommunityPost.class));
        assertEquals(-1,((org.bson.Document)update.getAllValues().getFirst().getUpdateObject().get("$inc")).get("reply_count"));
        assertTrue(update.getAllValues().get(1).getUpdateObject().containsKey("$unset"));
    }
    @Test void deletedPostHidesRepliesAndRejectsWrites() { ownReply();post.setDeleted(true);error(ErrorCode.RESOURCE_NOT_FOUND,()->service.createReply("post",new ReplyRequest("x")));error(ErrorCode.RESOURCE_NOT_FOUND,()->service.listReplies("post","oldest",1,20));error(ErrorCode.RESOURCE_NOT_FOUND,()->service.editReply("reply",new ReplyRequest("x"))); }
    @Test void guestMineFalse() { SecurityContextHolder.clearContext();assertFalse(service.readPost("post").mine()); }

    @Test void editUsesPartialUpdateWithoutReplyCount() { post.setModerationStatus(CommunityModerationStatus.PENDING);
        post.setReplyCount(2); service.editPost("post",new EditPostRequest("Changed","Body",null));
        var update=org.mockito.ArgumentCaptor.forClass(Update.class); verify(mongo).updateFirst(any(Query.class),update.capture(),eq(CommunityPost.class));
        var fields=(org.bson.Document)update.getValue().getUpdateObject().get("$set");
        assertEquals(Set.of("title","body","body_format","source_roadmap_id","updated_at","search_text","media_file_ids","moderation_status","submitted_at"),fields.keySet());
        assertFalse(update.getValue().getUpdateObject().toString().contains("reply_count"));verify(posts,never()).save(any());assertEquals(2,service.readPost("post").replyCount());
    }
    @Test void deleteUsesPartialUpdateWithoutReplyCount() {
        service.deletePost("post");var update=org.mockito.ArgumentCaptor.forClass(Update.class);verify(mongo).updateFirst(any(Query.class),update.capture(),eq(CommunityPost.class));
        assertEquals(Set.of("deleted","deleted_at","deleted_by"),((org.bson.Document)update.getValue().getUpdateObject().get("$set")).keySet());
        assertFalse(update.getValue().getUpdateObject().toString().contains("reply_count"));verify(posts,never()).save(any());
    }
    @Test void unchangedPrivateSourceAllowsTitleEdit() { post.setModerationStatus(CommunityModerationStatus.PENDING);
        post.setSourceRoadmapId("private");assertEquals("Changed",service.editPost("post",new EditPostRequest("Changed","Body","private")).title());
        verify(roadmaps,times(1)).findByIdAndScopeAndIsDeletedFalse("private",EAccessStatusRoadmap.PUBLIC);
    }
    @Test void changingToNewPrivateSourceRejected() {
        post.setSourceRoadmapId("old");error(ErrorCode.ROADMAP_NOT_EXISTED,()->service.editPost("post",new EditPostRequest("Changed","Body","new-private")));
        verify(mongo,never()).updateFirst(any(Query.class),any(Update.class),eq(CommunityPost.class));
    }
    @Test void nullSourcePreservesExisting() {
        post.setSourceRoadmapId("private");service.editPost("post",new EditPostRequest("Changed","Body",null));assertEquals("private",post.getSourceRoadmapId());
    }
    @Test void emptySourceExplicitlyRemovesExisting() { post.setModerationStatus(CommunityModerationStatus.PENDING);
        post.setSourceRoadmapId("private");assertNull(service.editPost("post",new EditPostRequest("Changed","Body","")).source());assertNull(post.getSourceRoadmapId());verifyNoInteractions(roadmaps);
    }
    @Test void changedPublicSourceIsValidatedAndStored() { post.setModerationStatus(CommunityModerationStatus.PENDING);
        post.setSourceRoadmapId("old");when(roadmaps.findByIdAndScopeAndIsDeletedFalse("new-public",EAccessStatusRoadmap.PUBLIC)).thenReturn(Optional.of(new com.techmap.roadmap.entity.RoadMap()));
        assertEquals("new-public",service.editPost("post",new EditPostRequest("Changed","Body","new-public")).source().roadmapId());
    }
}
