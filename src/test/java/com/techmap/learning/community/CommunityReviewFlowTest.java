package com.techmap.learning.community;

import static com.techmap.learning.community.CommunityDtos.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.mongodb.client.result.UpdateResult;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.util.List;
import java.util.Optional;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/** Posts wait for an admin; edits of approved posts become a pending revision (D0). */
class CommunityReviewFlowTest {
    CommunityTopicRepository topics = mock(CommunityTopicRepository.class);
    CommunityPostRepository posts = mock(CommunityPostRepository.class);
    CommunityReplyRepository replies = mock(CommunityReplyRepository.class);
    CommunityReactionRepository reactions = mock(CommunityReactionRepository.class);
    MongoTemplate mongo = mock(MongoTemplate.class);
    CommunityService service = new CommunityService(topics, posts, replies, mock(RoadMapRepository.class), mongo, reactions);
    CommunityPost post;

    void login(String id, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(id, "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @BeforeEach void setup() {
        login("author", "STUDENT");
        var topic = new CommunityTopic(); topic.setId("topic"); topic.setName("Topic");
        when(topics.findByIdAndDeletedFalse("topic")).thenReturn(Optional.of(topic));
        when(posts.save(any())).thenAnswer(i -> { CommunityPost p = i.getArgument(0); p.setId("post"); return p; });
        post = new CommunityPost(); post.setId("post"); post.setAuthorId("author"); post.setTopicId("topic");
        post.setTitle("Old title"); post.setBody("Old body"); post.setPostType(CommunityPostType.QUESTION);
        when(posts.findByIdAndDeletedFalse("post")).thenAnswer(i -> Optional.of(post));
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    void error(ErrorCode code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(AppException.class, action).getErrorCode());
    }
    Document set(Update update) { return (Document) update.getUpdateObject().get("$set"); }
    Update lastPostUpdate() {
        var captor = ArgumentCaptor.forClass(Update.class);
        verify(mongo, atLeastOnce()).updateFirst(any(Query.class), captor.capture(), eq(CommunityPost.class));
        return captor.getValue();
    }

    @Test void newPostIsPendingWithRoleAndSubmissionTime() {
        login("teacher", "TEACHER");
        var view = service.createPost("topic", new PostRequest(CommunityPostType.POST, "Title", "Body", null));
        var saved = ArgumentCaptor.forClass(CommunityPost.class);
        verify(posts).save(saved.capture());
        assertEquals(CommunityModerationStatus.PENDING, saved.getValue().getModerationStatus());
        assertNotNull(saved.getValue().getSubmittedAt());
        assertEquals(CommunityAuthorRole.TEACHER, saved.getValue().getAuthorRole());
        assertEquals(CommunityModerationStatus.PENDING, view.moderationStatus());
    }

    @Test void pendingAndRejectedPostsAreHiddenFromEveryoneButTheAuthorAndAdmins() {
        for (var status : List.of(CommunityModerationStatus.PENDING, CommunityModerationStatus.REJECTED)) {
            post.setModerationStatus(status);
            assertEquals("post", service.readPost("post").id());
            login("other", "TEACHER");
            error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.readPost("post"));
            error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.listReplies("post", "oldest", 1, 20));
            SecurityContextHolder.clearContext();
            error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.readPost("post"));
            login("admin", "ADMIN");
            assertEquals("post", service.readPost("post").id());
            login("author", "STUDENT");
        }
    }

    @Test void unreviewedPostsTakeNoRepliesLikesQuotesAcceptedAnswersOrReports() {
        post.setModerationStatus(CommunityModerationStatus.PENDING);
        login("other", "STUDENT");
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.createReply("post", new ReplyRequest("x")));
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.like(CommunityTargetType.POST, "post"));
        login("author", "STUDENT");
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.createReply("post", new ReplyRequest("x")));
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.acceptReply("post", "reply"));
        verify(reactions, never()).insert(any(CommunityReaction.class));
    }

    @Test void legacyPostWithoutStatusReadsAsApproved() {
        login("other", "STUDENT");
        var view = service.readPost("post");
        assertEquals(CommunityModerationStatus.APPROVED, view.moderationStatus());
        assertNull(view.rejectionReason());
        assertNull(view.pendingRevision());
    }

    @Test void editingAnApprovedPostStoresOnlyAPendingRevision() {
        post.setModerationStatus(CommunityModerationStatus.APPROVED);
        var view = service.editPost("post", new EditPostRequest("New title", "New body", null));
        var update = lastPostUpdate();
        assertEquals(java.util.Set.of("pending_revision"), set(update).keySet());
        var revision = (CommunityPendingRevision) set(update).get("pending_revision");
        assertEquals("New title", revision.getTitle());
        assertEquals("New body", revision.getBody());
        assertEquals(CommunityModerationStatus.PENDING, revision.getStatus());
        assertNotNull(revision.getSubmittedAt());
        assertEquals("Old title", view.title(), "readers keep seeing the approved version");
        assertEquals(CommunityModerationStatus.APPROVED, view.moderationStatus());
    }

    @Test void theAuthorSeesTheirPendingRevisionAndOthersDoNot() {
        post.setModerationStatus(CommunityModerationStatus.APPROVED);
        var revision = new CommunityPendingRevision();
        revision.setTitle("New title"); revision.setBody("New body"); revision.setStatus(CommunityModerationStatus.REJECTED);
        revision.setRejectionReason("Too vague");
        post.setPendingRevision(revision);
        var mine = service.readPost("post");
        assertEquals("New title", mine.pendingRevision().title());
        assertEquals("Too vague", mine.pendingRevision().rejectionReason());
        login("other", "STUDENT");
        var theirs = service.readPost("post");
        assertNull(theirs.pendingRevision());
        assertEquals("Old title", theirs.title());
    }

    @Test void aSecondEditReplacesTheSinglePendingRevision() {
        post.setModerationStatus(CommunityModerationStatus.APPROVED);
        var existing = new CommunityPendingRevision();
        existing.setStatus(CommunityModerationStatus.REJECTED); existing.setTitle("First try"); existing.setBody("b");
        post.setPendingRevision(existing);
        service.editPost("post", new EditPostRequest("Second try", "Body", null));
        var revision = (CommunityPendingRevision) set(lastPostUpdate()).get("pending_revision");
        assertEquals("Second try", revision.getTitle());
        assertEquals(CommunityModerationStatus.PENDING, revision.getStatus());
        assertNull(revision.getRejectionReason());
    }

    @Test void editingARejectedPostRewritesItAndSendsItBack() {
        post.setModerationStatus(CommunityModerationStatus.REJECTED);
        post.setRejectionReason("Missing the error message");
        service.editPost("post", new EditPostRequest("Fixed title", "Fixed body", null));
        var update = lastPostUpdate();
        assertEquals("Fixed title", set(update).getString("title"));
        assertEquals(CommunityModerationStatus.PENDING, set(update).get("moderation_status"));
        assertNotNull(set(update).get("submitted_at"));
        var unset = (Document) update.getUpdateObject().get("$unset");
        assertTrue(unset.keySet().containsAll(List.of("rejection_reason", "reviewed_by", "reviewed_at")));
    }

    @Test void editingAPendingPostKeepsItPendingWithoutARevision() {
        post.setModerationStatus(CommunityModerationStatus.PENDING);
        service.editPost("post", new EditPostRequest("Better title", "Body", null));
        var update = lastPostUpdate();
        assertFalse(set(update).containsKey("pending_revision"));
        assertEquals(CommunityModerationStatus.PENDING, set(update).get("moderation_status"));
    }

    @Test void onlyTheAuthorEditsAndRevisionSourcesAreValidated() {
        post.setModerationStatus(CommunityModerationStatus.APPROVED);
        login("other", "TEACHER");
        error(ErrorCode.FORBIDDEN, () -> service.editPost("post", new EditPostRequest("T", "B", null)));
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class));
    }

    @Test void myPostsNeedsALoginAndAValidStatus() {
        SecurityContextHolder.clearContext();
        error(ErrorCode.UNAUTHENTICATED, () -> service.myPosts(null, 1, 20));
        login("author", "STUDENT");
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.myPosts("DONE", 1, 20));
    }

    @Test void myPostsFiltersByAuthorAndRejectedIncludesRejectedRevisions() {
        when(mongo.count(any(Query.class), eq(CommunityPost.class))).thenReturn(0L);
        when(mongo.find(any(Query.class), eq(CommunityPost.class))).thenReturn(List.of());
        service.myPosts("REJECTED", 1, 20);
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(CommunityPost.class));
        var object = query.getValue().getQueryObject();
        assertEquals("author", object.get("authorId"));
        assertEquals(false, object.get("deleted"));
        assertTrue(object.containsKey("$or"));
        assertTrue(object.get("$or").toString().contains("pendingRevision.status"));
    }
}
