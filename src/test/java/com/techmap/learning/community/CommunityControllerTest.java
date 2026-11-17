package com.techmap.learning.community;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.data.mongodb.core.MongoTemplate;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.*;

class CommunityControllerTest {
 CommunityTopicRepository topics=mock(CommunityTopicRepository.class);
 CommunityPostRepository posts=mock(CommunityPostRepository.class);
 CommunityReplyRepository replies=mock(CommunityReplyRepository.class);
 MongoTemplate mongo=mock(MongoTemplate.class);
 CommunityService service=new CommunityService(topics,posts,replies,mock(RoadMapRepository.class),mongo,mock(CommunityReactionRepository.class));
 RoadMapRepository roadmaps = mock(RoadMapRepository.class);
 CommunityModerationService moderation=mock(CommunityModerationService.class);
 MockMvc mvc=MockMvcBuilders.standaloneSetup(new CommunityController(service,moderation)).build();
 @BeforeEach void auth(){var jwt=Jwt.withTokenValue("test").header("alg","none").claim("sub","student").claim("name","Student Name").build();SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,List.of(new SimpleGrantedAuthority("ROLE_STUDENT"))));}
 @AfterEach void clear(){SecurityContextHolder.clearContext();}
 @Test void bodyFormatContractAndUnknownValue() throws Exception {
  var topic=new CommunityTopic();topic.setId("topic");when(topics.findByIdAndDeletedFalse("topic")).thenReturn(Optional.of(topic));
  when(posts.save(any())).thenAnswer(i->{CommunityPost p=i.getArgument(0);p.setId("post");return p;});
  String root="/api/v1/community/topics/topic/posts";
  mvc.perform(post(root).contentType("application/json").content("{\"postType\":\"POST\",\"title\":\"Title\",\"body\":\" <b>Text</b> \"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.result.bodyFormat").value("PLAIN")).andExpect(jsonPath("$.result.body").value(" <b>Text</b> "));
  mvc.perform(post(root).contentType("application/json").content("{\"postType\":\"POST\",\"title\":\"Title\",\"body\":\"<p>Text</p><script>bad()</script>\",\"bodyFormat\":\"HTML\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.result.bodyFormat").value("HTML")).andExpect(jsonPath("$.result.body").value("<p>Text</p>"));
  mvc.perform(post(root).contentType("application/json").content("{\"postType\":\"POST\",\"title\":\"Title\",\"body\":\"Text\",\"bodyFormat\":\"UNKNOWN\"}"))
   .andExpect(status().isBadRequest());
 }
 @Test void feedBothPrefixesAndValidation() throws Exception {
  when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class),eq(CommunityPost.class))).thenReturn(List.of());
  for(String root:List.of("/api/v1/community","/learning/api/v1/community")) {
   mvc.perform(get(root+"/posts")).andExpect(status().isOk()).andExpect(jsonPath("$.result.currentPage").value(1)).andExpect(jsonPath("$.result.pageSize").value(20));
   mvc.perform(get(root+"/posts?sort=replies&size=500&page=0")).andExpect(status().isOk()).andExpect(jsonPath("$.result.pageSize").value(50)).andExpect(jsonPath("$.result.currentPage").value(1));
   mvc.perform(get(root+"/posts?type=WRONG")).andExpect(status().isBadRequest());
   mvc.perform(get(root+"/posts?sort=WRONG")).andExpect(status().isBadRequest());
   mvc.perform(get(root+"/posts?topicId=missing")).andExpect(status().isNotFound());
  }
 }
 @Test void searchQueryIsAcceptedOnBothPrefixesAndValidated() throws Exception {
  when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class),eq(CommunityPost.class))).thenReturn(List.of());
  for(String root:List.of("/api/v1/community","/learning/api/v1/community")) {
   mvc.perform(get(root+"/posts?q=lap%20trinh")).andExpect(status().isOk()).andExpect(jsonPath("$.result.currentPage").value(1));
   mvc.perform(get(root+"/posts?q=%20%20")).andExpect(status().isOk());
   mvc.perform(get(root+"/posts?q=a")).andExpect(status().isBadRequest());
   mvc.perform(get(root+"/posts?q="+"x".repeat(101))).andExpect(status().isBadRequest());
  }
 }
 @Test void studentTopicForbidden() throws Exception { mvc.perform(post("/api/v1/community/topics").contentType("application/json").content("{\"name\":\"Topic\"}")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(ErrorCode.FORBIDDEN.getCode())); }
 @Test void missingPostMapped() throws Exception { mvc.perform(get("/api/v1/community/posts/missing")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(ErrorCode.RESOURCE_NOT_FOUND.getCode())); }
 @Test void invalidBody() throws Exception { mvc.perform(post("/api/v1/community/topics").contentType("application/json").content("{\"name\":\"\"}")).andExpect(status().isBadRequest()); }
 @Test void malformedBody() throws Exception {mvc.perform(post("/api/v1/community/topics").contentType("application/json").content("{")).andExpect(status().isBadRequest());}
 @Test void jwtIdentityAndSourceContract() throws Exception {
  var topic=new CommunityTopic();topic.setId("topic");when(topics.findByIdAndDeletedFalse("topic")).thenReturn(Optional.of(topic));when(posts.save(any())).thenAnswer(i->{CommunityPost p=i.getArgument(0);p.setId("post");return p;});
  mvc.perform(post("/learning/api/v1/community/topics/topic/posts").contentType("application/json").content("{\"postType\":\"QUESTION\",\"title\":\"Help\",\"body\":\"Question\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.result.authorId").value("student")).andExpect(jsonPath("$.result.authorName").value("Student Name")).andExpect(jsonPath("$.result.userId").doesNotExist()).andExpect(jsonPath("$.result.mine").value(true));
 }
 @Test void unavailableSourceOmitsMetadata() throws Exception {var p=new CommunityPost();p.setId("post");p.setSourceRoadmapId("private");when(posts.findByIdAndDeletedFalse("post")).thenReturn(Optional.of(p));mvc.perform(get("/api/v1/community/posts/post")).andExpect(status().isOk()).andExpect(jsonPath("$.result.source.roadmapId").value("private")).andExpect(jsonPath("$.result.source.status").value("UNAVAILABLE")).andExpect(jsonPath("$.result.source.name").doesNotExist()).andExpect(jsonPath("$.result.source.description").doesNotExist());}
 @Test void sizeClamped() throws Exception {var topic=new CommunityTopic();when(topics.findByIdAndDeletedFalse("topic")).thenReturn(Optional.of(topic));when(posts.findByTopicIdAndDeletedFalse(eq("topic"),any())).thenAnswer(i->new org.springframework.data.domain.PageImpl<>(List.of(),i.getArgument(1),0));mvc.perform(get("/api/v1/community/topics/topic/posts?size=500")).andExpect(status().isOk()).andExpect(jsonPath("$.result.pageSize").value(50));}
 @Test void availableSourceContainsOnlyPreviewFields() throws Exception {
  var p=new CommunityPost();p.setId("post");p.setSourceRoadmapId("public");when(posts.findByIdAndDeletedFalse("post")).thenReturn(Optional.of(p));
  var r=new com.techmap.roadmap.entity.RoadMap();r.setName("Public");r.setDescription("Preview");
  when(roadmaps.findByIdAndScopeAndIsDeletedFalse("public",com.techmap.roadmap.enums.EAccessStatusRoadmap.PUBLIC)).thenReturn(Optional.of(r));
  var previewMvc=MockMvcBuilders.standaloneSetup(new CommunityController(new CommunityService(topics,posts,replies,roadmaps,mock(MongoTemplate.class),mock(CommunityReactionRepository.class)),mock(CommunityModerationService.class))).build();
  previewMvc.perform(get("/api/v1/community/posts/post")).andExpect(status().isOk())
   .andExpect(jsonPath("$.result.source.length()").value(4)).andExpect(jsonPath("$.result.source.roadmapId").value("public"))
   .andExpect(jsonPath("$.result.source.status").value("AVAILABLE")).andExpect(jsonPath("$.result.source.name").value("Public"))
   .andExpect(jsonPath("$.result.source.description").value("Preview")).andExpect(jsonPath("$.result.classId").doesNotExist());
 }
 @Test void replyBodyIgnoresAClientSuppliedRoleAndReturnsTheServerRole() throws Exception {
  var post=new CommunityPost();post.setId("post");post.setAuthorId("asker");when(posts.findByIdAndDeletedFalse("post")).thenReturn(Optional.of(post));
  when(replies.save(any())).thenAnswer(i->{CommunityReply r=i.getArgument(0);r.setId("reply");return r;});
  mvc.perform(post("/api/v1/community/posts/post/replies").contentType("application/json")
    .content("{\"body\":\"hi\",\"authorRole\":\"TEACHER\",\"likeCount\":99}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.result.authorRole").value("STUDENT")).andExpect(jsonPath("$.result.likeCount").value(0))
   .andExpect(jsonPath("$.result.bodyFormat").value("PLAIN"));
 }
 @Test void replySortParameterIsValidated() throws Exception {
  var post=new CommunityPost();post.setId("post");when(posts.findByIdAndDeletedFalse("post")).thenReturn(Optional.of(post));
  when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class),eq(CommunityReply.class))).thenReturn(List.of());
  for(String sort:List.of("oldest","newest","liked"))
   mvc.perform(get("/api/v1/community/posts/post/replies?sort="+sort)).andExpect(status().isOk());
  mvc.perform(get("/api/v1/community/posts/post/replies")).andExpect(status().isOk());
  mvc.perform(get("/api/v1/community/posts/post/replies?sort=random")).andExpect(status().isBadRequest());
 }
 @Test void likeEndpointsReturnTheCountAndWhetherTheViewerLikes() throws Exception {
  var post=new CommunityPost();post.setId("post");post.setAuthorId("asker");post.setLikeCount(4);when(posts.findByIdAndDeletedFalse("post")).thenReturn(Optional.of(post));
  for(String root:List.of("/api/v1/community","/learning/api/v1/community")) {
   mvc.perform(put(root+"/posts/post/like")).andExpect(status().isOk())
    .andExpect(jsonPath("$.result.likeCount").value(4)).andExpect(jsonPath("$.result.likedByMe").value(true));
   mvc.perform(delete(root+"/posts/post/like")).andExpect(status().isOk()).andExpect(jsonPath("$.result.likedByMe").value(false));
  }
 }
 @Test void reportFailuresKeepTheirStatusCodes() throws Exception {
  String body="{\"reason\":\"SPAM\"}";
  mvc.perform(post("/api/v1/community/posts/post/report").contentType("application/json").content(body)).andExpect(status().isOk());
  verify(moderation).report(CommunityTargetType.POST,"post",new CommunityDtos.ReportRequest(CommunityReportReason.SPAM,null));
  record Case(ErrorCode code,int status){}
  for(var c:List.of(new Case(ErrorCode.COMMUNITY_REPORT_DUPLICATE,409),new Case(ErrorCode.TOO_MANY_REQUESTS,429),new Case(ErrorCode.FORBIDDEN,403),new Case(ErrorCode.RESOURCE_NOT_FOUND,404))) {
   doThrow(new AppException(c.code())).when(moderation).report(eq(CommunityTargetType.REPLY),eq("reply"),any());
   mvc.perform(post("/api/v1/community/replies/reply/report").contentType("application/json").content(body))
    .andExpect(status().is(c.status())).andExpect(jsonPath("$.code").value(c.code().getCode()));
  }
  mvc.perform(post("/api/v1/community/posts/post/report").contentType("application/json").content("{\"reason\":\"BORING\"}")).andExpect(status().isBadRequest());
  mvc.perform(post("/api/v1/community/posts/post/report").contentType("application/json").content("{}")).andExpect(status().isBadRequest());
 }
 @Test void acceptedAnswerEndpointsRouteToTheService() throws Exception {
  var post=new CommunityPost();post.setId("post");post.setAuthorId("student");post.setPostType(CommunityPostType.QUESTION);
  when(posts.findByIdAndDeletedFalse("post")).thenReturn(Optional.of(post));
  var reply=new CommunityReply();reply.setId("reply");reply.setPostId("post");when(replies.findByIdAndDeletedFalse("reply")).thenReturn(Optional.of(reply));
  mvc.perform(put("/api/v1/community/posts/post/accepted-reply").contentType("application/json").content("{\"replyId\":\"reply\"}")).andExpect(status().isOk());
  mvc.perform(put("/api/v1/community/posts/post/accepted-reply").contentType("application/json").content("{}")).andExpect(status().isBadRequest());
  mvc.perform(delete("/api/v1/community/posts/post/accepted-reply")).andExpect(status().isOk());
 }
}
