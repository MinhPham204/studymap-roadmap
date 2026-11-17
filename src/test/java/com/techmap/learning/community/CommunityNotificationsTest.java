package com.techmap.learning.community;

import static com.techmap.learning.community.CommunityDtos.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.mongodb.client.result.UpdateResult;
import com.techmap.roadmap.audit.AdminAuditOutboxWriter;
import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.*;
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

/** Community notification events (add-community-notifications, groups 2.1 to 2.4). */
class CommunityNotificationsTest {
    static final LocalDateTime SUBMITTED = LocalDateTime.of(2026, 11, 13, 9, 30, 0);
    CommunityPostRepository posts = mock(CommunityPostRepository.class);
    CommunityReplyRepository replies = mock(CommunityReplyRepository.class);
    MongoTemplate mongo = mock(MongoTemplate.class);
    NotificationStreamPublisher publisher = mock(NotificationStreamPublisher.class);
    CommunityNotifier notifier = new CommunityNotifier(publisher);
    CommunityService service = new CommunityService(mock(CommunityTopicRepository.class), posts, replies,
            mock(RoadMapRepository.class), mongo, mock(CommunityReactionRepository.class));
    CommunityModerationService moderation = new CommunityModerationService(mock(CommunityTopicRepository.class), posts,
            replies, mock(CommunityReportRepository.class), mongo, mock(AdminAuditOutboxWriter.class));
    CommunityPost post;

    void login(String id, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(id, "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
    CommunityReply reply(String id, String author) {
        var r = new CommunityReply(); r.setId(id); r.setPostId("post"); r.setAuthorId(author); r.setAuthorName(author + "-name");
        r.setBody("Secret reply body"); r.setCreatedAt(LocalDateTime.of(2026, 1, 1, 0, 0));
        when(replies.findByIdAndDeletedFalse(id)).thenReturn(Optional.of(r));
        return r;
    }
    List<NotificationEventMessage> published() {
        var captor = ArgumentCaptor.forClass(NotificationEventMessage.class);
        verify(publisher, atLeast(0)).publish(captor.capture());
        return captor.getAllValues();
    }
    NotificationEventMessage only(String key) {
        var matches = published().stream().filter(m -> key.equals(m.getTemplateKey())).toList();
        assertEquals(1, matches.size(), key);
        return matches.get(0);
    }

    @BeforeEach void setup() {
        service.setNotifier(notifier);
        moderation.setNotifier(notifier);
        post = new CommunityPost(); post.setId("post"); post.setAuthorId("asker"); post.setAuthorName("Asker Name");
        post.setTopicId("topic"); post.setTitle("How to learn Java"); post.setPostType(CommunityPostType.QUESTION);
        when(posts.findByIdAndDeletedFalse("post")).thenReturn(Optional.of(post));
        when(replies.save(any())).thenAnswer(i -> { CommunityReply r = i.getArgument(0); r.setId("new-reply"); return r; });
        when(mongo.updateFirst(any(Query.class), any(Update.class), any(Class.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    // ---- 2.1 publisher failures never break the action ----
    @Test void aFailingPublisherDoesNotFailTheReply() {
        doThrow(new IllegalStateException("redis down")).when(publisher).publish(any());
        login("binh", "STUDENT");
        var view = assertDoesNotThrow(() -> service.createReply("post", new ReplyRequest("Hi", null, null)));
        assertEquals("new-reply", view.id());
        verify(replies).save(any());
    }

    // ---- 2.2 replies ----
    @Test void anotherUserReplyingNotifiesThePostAuthorOnly() {
        login("binh", "STUDENT");
        service.createReply("post", new ReplyRequest("Hi", null, null));
        var message = only("COMMUNITY_REPLY_ON_POST");
        assertEquals("asker", message.getReceiverUserId());
        assertEquals("COMMUNITY_POST", message.getReferenceType());
        assertEquals("post", message.getReferenceId());
        assertEquals("community-reply:new-reply:post", message.getMetadata().get("eventId"));
        assertEquals("How to learn Java", message.getMetadata().get("postTitle"));
        assertTrue(message.getMetadata().values().stream().noneMatch(v -> v.equals("Hi")), "reply body must not be in metadata");
        assertEquals(1, published().size());
    }
    @Test void theAuthorReplyingToTheirOwnPostNotifiesNobody() {
        login("asker", "STUDENT");
        service.createReply("post", new ReplyRequest("Update", null, null));
        verify(publisher, never()).publish(any());
    }
    @Test void quotingAnotherUserNotifiesThemAndThePostAuthor() {
        reply("lan-reply", "lan");
        login("binh", "STUDENT");
        service.createReply("post", new ReplyRequest("Agree", null, "lan-reply"));
        assertEquals("lan", only("COMMUNITY_REPLY_TO_REPLY").getReceiverUserId());
        assertEquals("community-reply:new-reply:quote", only("COMMUNITY_REPLY_TO_REPLY").getMetadata().get("eventId"));
        assertEquals("asker", only("COMMUNITY_REPLY_ON_POST").getReceiverUserId());
        assertEquals(2, published().size());
    }
    @Test void quotingThePostAuthorGivesThemExactlyOneNotification() {
        reply("asker-reply", "asker");
        login("binh", "STUDENT");
        service.createReply("post", new ReplyRequest("Thanks", null, "asker-reply"));
        assertEquals(1, published().size());
        assertEquals("asker", only("COMMUNITY_REPLY_TO_REPLY").getReceiverUserId());
    }
    @Test void quotingYourOwnReplyNotifiesOnlyThePostAuthor() {
        reply("binh-reply", "binh");
        login("binh", "STUDENT");
        service.createReply("post", new ReplyRequest("More", null, "binh-reply"));
        assertEquals(1, published().size());
        assertEquals("asker", only("COMMUNITY_REPLY_ON_POST").getReceiverUserId());
    }
    @Test void aRejectedReplyPublishesNothing() {
        login("binh", "STUDENT");
        post.setHidden(true);
        assertThrows(AppException.class, () -> service.createReply("post", new ReplyRequest("Hi", null, null)));
        verify(publisher, never()).publish(any());
    }

    // ---- 2.3 review ----
    CommunityPendingRevision revision(CommunityModerationStatus status) {
        var r = new CommunityPendingRevision(); r.setTitle("Edited title"); r.setBody("<p>New</p>");
        r.setBodyFormat(CommunityBodyFormat.HTML); r.setSubmittedAt(SUBMITTED.plusMinutes(10)); r.setStatus(status);
        return r;
    }
    @Test void approvingANewPostNotifiesTheAuthorWithoutAnyReason() {
        login("admin", "ADMIN");
        post.setModerationStatus(CommunityModerationStatus.PENDING); post.setSubmittedAt(SUBMITTED);
        moderation.approve("post", SUBMITTED);
        var m = only("COMMUNITY_POST_APPROVED");
        assertEquals("asker", m.getReceiverUserId());
        assertEquals("NEW", m.getMetadata().get("kind"));
        assertEquals("community-review:post:" + SUBMITTED, m.getMetadata().get("eventId"));
    }
    @Test void rejectingANewPostNeverCarriesTheReason() {
        login("admin", "ADMIN");
        post.setModerationStatus(CommunityModerationStatus.PENDING); post.setSubmittedAt(SUBMITTED);
        moderation.reject("post", SUBMITTED, "Private moderation reason");
        var m = only("COMMUNITY_POST_REJECTED");
        assertEquals("NEW", m.getMetadata().get("kind"));
        assertTrue(m.getMetadata().values().stream().noneMatch(v -> v.contains("Private moderation reason")));
    }
    @Test void approvingAndRejectingARevisionAreMarkedRevisionWithTheEditedTitle() {
        login("admin", "ADMIN");
        post.setModerationStatus(CommunityModerationStatus.APPROVED);
        post.setPendingRevision(revision(CommunityModerationStatus.PENDING));
        moderation.approve("post", SUBMITTED.plusMinutes(10));
        var approved = only("COMMUNITY_POST_APPROVED");
        assertEquals("REVISION", approved.getMetadata().get("kind"));
        assertEquals("Edited title", approved.getMetadata().get("postTitle"));
        post.setPendingRevision(revision(CommunityModerationStatus.PENDING));
        moderation.reject("post", SUBMITTED.plusMinutes(10), "Too short");
        var rejected = only("COMMUNITY_POST_REJECTED");
        assertEquals("REVISION", rejected.getMetadata().get("kind"));
    }
    @Test void aStaleSubmissionPublishesNothing() {
        login("admin", "ADMIN");
        post.setModerationStatus(CommunityModerationStatus.PENDING); post.setSubmittedAt(SUBMITTED.plusMinutes(5));
        var error = assertThrows(AppException.class, () -> moderation.approve("post", SUBMITTED));
        assertEquals(ErrorCode.COMMUNITY_SUBMISSION_STALE, error.getErrorCode());
        verify(publisher, never()).publish(any());
    }

    // ---- 2.4 accepted answer ----
    @Test void acceptingNotifiesTheReplyAuthorOnceKeyedByPostAndReply() {
        reply("lan-reply", "lan");
        login("asker", "STUDENT");
        service.acceptReply("post", "lan-reply");
        var m = only("COMMUNITY_REPLY_ACCEPTED");
        assertEquals("lan", m.getReceiverUserId());
        assertEquals("community-accept:post:lan-reply", m.getMetadata().get("eventId"));
        assertEquals("Asker Name", m.getMetadata().get("actorName"));
    }
    @Test void acceptingYourOwnReplyAndUnacceptingNotifyNobody() {
        reply("own-reply", "asker");
        login("asker", "STUDENT");
        service.acceptReply("post", "own-reply");
        service.unacceptReply("post");
        verify(publisher, never()).publish(any());
    }
}
