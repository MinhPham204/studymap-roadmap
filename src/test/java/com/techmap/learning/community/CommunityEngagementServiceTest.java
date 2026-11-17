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
import java.util.*;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/** Likes, quotes, formatted replies, sorting, accepted answers and the teacher label (groups 2-4). */
class CommunityEngagementServiceTest {
    CommunityTopicRepository topics = mock(CommunityTopicRepository.class);
    CommunityPostRepository posts = mock(CommunityPostRepository.class);
    CommunityReplyRepository replies = mock(CommunityReplyRepository.class);
    CommunityReactionRepository reactions = mock(CommunityReactionRepository.class);
    MongoTemplate mongo = mock(MongoTemplate.class);
    CommunityService service = new CommunityService(topics, posts, replies, mock(RoadMapRepository.class), mongo, reactions);
    CommunityPost post;
    CommunityReply reply;
    /** user ids that currently like "reply"; stands in for the reaction collection. */
    Set<String> likers = new HashSet<>();

    void login(String id, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(id, "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
    void error(ErrorCode code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(AppException.class, action).getErrorCode());
    }
    CommunityReply reply(String id, String author, String body) {
        var r = new CommunityReply(); r.setId(id); r.setPostId("post"); r.setAuthorId(author); r.setAuthorName(author);
        r.setBody(body); r.setCreatedAt(java.time.LocalDateTime.of(2026, 1, 1, 0, 0));
        when(replies.findByIdAndDeletedFalse(id)).thenAnswer(i -> Boolean.TRUE.equals(r.getDeleted()) ? Optional.empty() : Optional.of(r));
        return r;
    }

    @BeforeEach void setup() {
        login("student", "STUDENT");
        post = new CommunityPost(); post.setId("post"); post.setAuthorId("asker"); post.setTopicId("topic");
        post.setPostType(CommunityPostType.QUESTION);
        when(posts.findByIdAndDeletedFalse("post")).thenAnswer(i -> Boolean.TRUE.equals(post.getDeleted()) ? Optional.empty() : Optional.of(post));
        when(replies.save(any())).thenAnswer(i -> { CommunityReply r = i.getArgument(0); r.setId("new-reply"); return r; });
        reply = reply("reply", "lan", "Lan answer");
        when(reactions.existsByTargetTypeAndTargetIdAndUserId(eq(CommunityTargetType.REPLY), eq("reply"), any()))
                .thenAnswer(i -> likers.contains(i.<String>getArgument(2)));
        when(reactions.insert(any(CommunityReaction.class))).thenAnswer(i -> {
            CommunityReaction r = i.getArgument(0); likers.add(r.getUserId()); return r; });
        when(reactions.deleteByTargetTypeAndTargetIdAndUserId(eq(CommunityTargetType.REPLY), eq("reply"), any()))
                .thenAnswer(i -> likers.remove(i.<String>getArgument(2)) ? 1L : 0L);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(CommunityReply.class))).thenAnswer(i -> {
            var inc = (Document) ((Update) i.getArgument(1)).getUpdateObject().get("$inc");
            if (inc != null) reply.setLikeCount(reply.getLikeCount() + ((Number) inc.get("like_count")).longValue());
            return UpdateResult.acknowledged(1, 1L, null);
        });
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    // ---- likes (2.1) ----
    @Test void likeThenUnlikeMovesTheCountAndLikedByMe() {
        reply.setLikeCount(2);
        var liked = service.like(CommunityTargetType.REPLY, "reply");
        assertEquals(3, liked.likeCount()); assertTrue(liked.likedByMe());
        var unliked = service.unlike(CommunityTargetType.REPLY, "reply");
        assertEquals(2, unliked.likeCount()); assertFalse(unliked.likedByMe());
    }
    @Test void likingTwiceCountsOnce() {
        service.like(CommunityTargetType.REPLY, "reply");
        service.like(CommunityTargetType.REPLY, "reply");
        assertEquals(1, reply.getLikeCount());
        verify(reactions, times(1)).insert(any(CommunityReaction.class));
    }
    @Test void unlikingWithoutALikeChangesNothing() {
        assertEquals(0, service.unlike(CommunityTargetType.REPLY, "reply").likeCount());
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(CommunityReply.class));
    }
    @Test void aLostInsertRaceDoesNotIncrementTheCount() {
        when(reactions.insert(any(CommunityReaction.class))).thenThrow(new DuplicateKeyException("dup"));
        service.like(CommunityTargetType.REPLY, "reply");
        assertEquals(0, reply.getLikeCount());
    }
    @Test void decrementsNeverGoBelowZero() {
        likers.add("student");
        service.unlike(CommunityTargetType.REPLY, "reply");
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).updateFirst(query.capture(), any(Update.class), eq(CommunityReply.class));
        assertTrue(query.getValue().getQueryObject().containsKey("like_count"));
    }
    @Test void likingAPostCountsOnThePost() {
        when(reactions.existsByTargetTypeAndTargetIdAndUserId(CommunityTargetType.POST, "post", "student")).thenReturn(false);
        service.like(CommunityTargetType.POST, "post");
        var saved = ArgumentCaptor.forClass(CommunityReaction.class);
        verify(reactions).insert(saved.capture());
        assertEquals("post", saved.getValue().getPostId());
        verify(mongo).updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class));
    }
    @Test void guestsCannotLike() {
        SecurityContextHolder.clearContext();
        error(ErrorCode.UNAUTHENTICATED, () -> service.like(CommunityTargetType.REPLY, "reply"));
        verify(reactions, never()).insert(any(CommunityReaction.class));
    }
    @Test void deletedOrHiddenContentCannotBeLiked() {
        reply.setHidden(true);
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.like(CommunityTargetType.REPLY, "reply"));
        reply.setHidden(null); reply.setDeleted(true);
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.like(CommunityTargetType.REPLY, "reply"));
        reply.setDeleted(false); post.setHidden(true);
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.like(CommunityTargetType.REPLY, "reply"));
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.like(CommunityTargetType.POST, "post"));
        verify(reactions, never()).insert(any(CommunityReaction.class));
    }
    @Test void replyListMarksWhatTheViewerLikes() {
        when(mongo.count(any(Query.class), eq(CommunityReply.class))).thenReturn(1L);
        when(mongo.find(any(Query.class), eq(CommunityReply.class))).thenReturn(List.of(reply));
        var other = new CommunityReaction(); other.setTargetId("reply");
        when(reactions.findByTargetTypeAndUserIdAndTargetIdIn(eq(CommunityTargetType.REPLY), eq("student"), any())).thenReturn(List.of(other));
        assertTrue(service.listReplies("post", "oldest", 1, 20).getData().getFirst().likedByMe());
        SecurityContextHolder.clearContext();
        assertFalse(service.listReplies("post", "oldest", 1, 20).getData().getFirst().likedByMe());
    }

    // ---- quotes (3.1) ----
    @Test void quoteOfAReplyInTheSamePostIsStoredAndShown() {
        var quoted = service.createReply("post", new ReplyRequest("I agree", null, "reply"));
        var saved = ArgumentCaptor.forClass(CommunityReply.class);
        verify(replies).save(saved.capture());
        assertEquals("reply", saved.getValue().getQuotedReplyId());
        when(replies.findAllById(List.of("reply"))).thenReturn(List.of(reply));
        when(mongo.count(any(Query.class), eq(CommunityReply.class))).thenReturn(1L);
        var withQuote = new CommunityReply(); withQuote.setId("q"); withQuote.setPostId("post"); withQuote.setQuotedReplyId("reply");
        withQuote.setAuthorId("student"); withQuote.setBody("I agree");
        when(mongo.find(any(Query.class), eq(CommunityReply.class))).thenReturn(List.of(withQuote));
        var quote = service.listReplies("post", "oldest", 1, 20).getData().getFirst().quote();
        assertTrue(quote.available()); assertEquals("lan", quote.authorName()); assertEquals("Lan answer", quote.excerpt());
        assertNotNull(quoted);
    }
    @Test void quoteOfAnotherPostOrAMissingReplyIsRejected() {
        var other = reply("other-post-reply", "huy", "x"); other.setPostId("another");
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.createReply("post", new ReplyRequest("x", null, "other-post-reply")));
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.createReply("post", new ReplyRequest("x", null, "missing")));
        verify(replies, never()).save(any());
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class));
    }
    @Test void aHiddenReplyCannotBeQuoted() {
        reply.setHidden(true);
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.createReply("post", new ReplyRequest("x", null, "reply")));
    }
    @Test void aRemovedOriginalShowsNoOldExcerpt() {
        var withQuote = new CommunityReply(); withQuote.setId("q"); withQuote.setPostId("post"); withQuote.setQuotedReplyId("reply");
        withQuote.setAuthorId("student"); withQuote.setBody("I agree");
        reply.setDeleted(true);
        when(replies.findAllById(List.of("reply"))).thenReturn(List.of(reply));
        when(mongo.find(any(Query.class), eq(CommunityReply.class))).thenReturn(List.of(withQuote));
        var quote = service.listReplies("post", "oldest", 1, 20).getData().getFirst().quote();
        assertFalse(quote.available()); assertNull(quote.excerpt()); assertNull(quote.authorName());
        reply.setDeleted(false); reply.setHidden(true);
        assertFalse(service.listReplies("post", "oldest", 1, 20).getData().getFirst().quote().available());
    }

    // ---- formatting (3.2) ----
    @Test void formattedReplyKeepsCodeAndLinksAndLosesEverythingDangerous() {
        String raw = "<p>See <a href=\"https://example.com/doc\">docs</a></p><pre><code>int x = 1;</code></pre>"
                + "<script>alert(1)</script><img src=x onerror=alert(1)><a href=\"javascript:alert(1)\">bad</a>";
        var view = service.createReply("post", new ReplyRequest(raw, CommunityBodyFormat.HTML, null));
        assertEquals(CommunityBodyFormat.HTML, view.bodyFormat());
        assertTrue(view.body().contains("<pre><code>int x = 1;</code></pre>"));
        assertTrue(view.body().contains("href=\"https://example.com/doc\""));
        for (String forbidden : List.of("script", "onerror", "<img", "javascript:"))
            assertFalse(view.body().contains(forbidden), forbidden);
    }
    @Test void formattedReplyCountsOnlyVisibleTextAgainstTheLimit() {
        String markup = "<p>" + "a".repeat(4900) + "</p>" + "<strong>b</strong>".repeat(40);
        assertDoesNotThrow(() -> service.createReply("post", new ReplyRequest(markup, CommunityBodyFormat.HTML, null)));
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID,
                () -> service.createReply("post", new ReplyRequest("<p>" + "a".repeat(5001) + "</p>", CommunityBodyFormat.HTML, null)));
    }
    @Test void requestsWithoutAFormatStayPlainAndAreNotParsedAsHtml() {
        var view = service.createReply("post", new ReplyRequest("<b>x</b>"));
        assertEquals(CommunityBodyFormat.PLAIN, view.bodyFormat());
        assertEquals("<b>x</b>", view.body());
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.createReply("post", new ReplyRequest("a".repeat(5001))));
    }
    @Test void legacyRepliesWithoutAFormatReadAsPlainText() {
        reply.setBody("<b>x</b>"); reply.setBodyFormat(null);
        when(mongo.find(any(Query.class), eq(CommunityReply.class))).thenReturn(List.of(reply));
        var view = service.listReplies("post", "oldest", 1, 20).getData().getFirst();
        assertEquals(CommunityBodyFormat.PLAIN, view.bodyFormat());
        assertEquals("<b>x</b>", view.body());
    }
    @Test void editingAReplyKeepsItsFormatAndSanitizes() {
        login("lan", "STUDENT");
        reply.setBodyFormat(CommunityBodyFormat.HTML);
        var view = service.editReply("reply", new ReplyRequest("<p>new</p><script>x()</script>"));
        assertEquals(CommunityBodyFormat.HTML, view.bodyFormat());
        assertEquals("<p>new</p>", view.body());
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), update.capture(), eq(CommunityReply.class));
        assertEquals(Set.of("body", "body_format", "updated_at", "media_file_ids"), ((Document) update.getValue().getUpdateObject().get("$set")).keySet());
    }

    // ---- sorting (3.3) ----
    @Test void sortOrdersAreStableAndUnknownValuesAreRejected() {
        when(mongo.find(any(Query.class), eq(CommunityReply.class))).thenReturn(List.of());
        for (String sort : List.of("oldest", "newest", "liked")) service.listReplies("post", sort, 1, 20);
        var queries = ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(3)).find(queries.capture(), eq(CommunityReply.class));
        var liked = queries.getAllValues().stream().map(q -> q.getSortObject())
                .filter(s -> s.containsKey("likeCount")).findFirst().orElseThrow();
        assertEquals(List.of("likeCount", "createdAt", "id"), new ArrayList<>(liked.keySet()));
        assertEquals(-1, ((Number) liked.get("likeCount")).intValue());
        assertEquals(1, ((Number) liked.get("createdAt")).intValue());
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.listReplies("post", "random", 1, 20));
        assertDoesNotThrow(() -> service.listReplies("post", null, 1, 20));
    }

    // ---- teacher label (3.4) ----
    @Test void roleComesFromTheTokenOnly() {
        assertEquals(CommunityAuthorRole.STUDENT, service.createReply("post", new ReplyRequest("a")).authorRole());
        login("teacher", "TEACHER");
        assertEquals(CommunityAuthorRole.TEACHER, service.createReply("post", new ReplyRequest("b")).authorRole());
    }
    @Test void repliesWrittenBeforeTheLabelExistedHaveNone() {
        when(mongo.find(any(Query.class), eq(CommunityReply.class))).thenReturn(List.of(reply));
        assertNull(service.listReplies("post", "oldest", 1, 20).getData().getFirst().authorRole());
    }

    // ---- accepted answer (4.1) ----
    @Test void theAskerAcceptsAChangesAndClearsAnAnswer() {
        login("asker", "STUDENT");
        service.acceptReply("post", "reply");
        var accept = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), accept.capture(), eq(CommunityPost.class));
        assertEquals("reply", ((Document) accept.getValue().getUpdateObject().get("$set")).get("accepted_reply_id"));
        service.unacceptReply("post");
        var all = ArgumentCaptor.forClass(Update.class);
        verify(mongo, times(2)).updateFirst(any(Query.class), all.capture(), eq(CommunityPost.class));
        assertTrue(((Document) all.getAllValues().get(1).getUpdateObject().get("$unset")).containsKey("accepted_reply_id"));
    }
    @Test void anyoneElseEvenATeacherIsForbidden() {
        login("teacher", "TEACHER");
        error(ErrorCode.FORBIDDEN, () -> service.acceptReply("post", "reply"));
        error(ErrorCode.FORBIDDEN, () -> service.unacceptReply("post"));
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class));
    }
    @Test void onlyQuestionsWithAVisibleReplyOfTheirOwnCanHaveAnAnswer() {
        login("asker", "STUDENT");
        post.setPostType(CommunityPostType.POST);
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.acceptReply("post", "reply"));
        post.setPostType(CommunityPostType.QUESTION);
        reply.setPostId("another");
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.acceptReply("post", "reply"));
        reply.setPostId("post"); reply.setHidden(true);
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.acceptReply("post", "reply"));
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.acceptReply("post", "missing"));
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class));
    }
    @Test void detailShowsTheAcceptedReplyAndSolved() {
        post.setAcceptedReplyId("reply");
        var view = service.readPost("post");
        assertTrue(view.solved());
        assertEquals("reply", view.acceptedReplyId());
        assertEquals("reply", view.acceptedReply().id());
        post.setPostType(CommunityPostType.POST);
        assertFalse(service.readPost("post").solved());
    }
    @Test void aHiddenAcceptedReplyIsNotShownInTheDetail() {
        post.setAcceptedReplyId("reply"); reply.setHidden(true);
        assertNull(service.readPost("post").acceptedReply());
    }
    @Test void deletingTheAcceptedReplyClearsItConditionally() {
        post.setAcceptedReplyId("reply");
        login("lan", "STUDENT");
        service.deleteReply("reply");
        var query = ArgumentCaptor.forClass(Query.class);
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo, atLeastOnce()).updateFirst(query.capture(), update.capture(), eq(CommunityPost.class));
        int last = update.getAllValues().size() - 1;
        assertTrue(update.getAllValues().get(last).getUpdateObject().containsKey("$unset"));
        assertEquals("reply", query.getAllValues().get(last).getQueryObject().get("acceptedReplyId"));
    }

    // ---- hidden content (5.2) and the feed flag (4.1) ----
    @Test void aHiddenPostIsGoneForEveryoneButItsAuthor() {
        post.setHidden(true);
        login("other", "STUDENT");
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.readPost("post"));
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.listReplies("post", "oldest", 1, 20));
        SecurityContextHolder.clearContext();
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.readPost("post"));
        login("asker", "STUDENT");
        var mine = service.readPost("post");
        assertTrue(mine.hidden());
        assertEquals("post", mine.id());
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.createReply("post", new ReplyRequest("x")));
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.acceptReply("post", "reply"));
    }
    @Test void aHiddenReplyIsAnEmptySlotForOthersAndFullForItsAuthor() {
        reply.setHidden(true); reply.setAuthorRole(CommunityAuthorRole.TEACHER);
        reply.setQuotedReplyId("x");
        when(mongo.find(any(Query.class), eq(CommunityReply.class))).thenReturn(List.of(reply));
        var others = service.listReplies("post", "oldest", 1, 20).getData().getFirst();
        assertTrue(others.hidden());
        assertNull(others.body()); assertNull(others.authorId()); assertNull(others.authorName());
        assertNull(others.authorRole()); assertNull(others.quote());
        assertEquals("reply", others.id());
        login("lan", "STUDENT");
        var author = service.listReplies("post", "oldest", 1, 20).getData().getFirst();
        assertTrue(author.hidden());
        assertEquals("Lan answer", author.body());
        assertTrue(author.mine());
    }
    @Test void feedCardsCarryTheSolvedFlag() {
        post.setAcceptedReplyId("reply");
        when(mongo.find(any(Query.class), eq(CommunityPost.class))).thenReturn(List.of(post));
        when(mongo.count(any(Query.class), eq(CommunityPost.class))).thenReturn(1L);
        assertTrue(service.feed(null, null, "recent", 1, 20).getData().getFirst().solved());
        post.setAcceptedReplyId(null);
        assertFalse(service.feed(null, null, "recent", 1, 20).getData().getFirst().solved());
    }
}
