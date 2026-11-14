package com.techmap.learning.community;

import static com.techmap.learning.community.CommunityDtos.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.roadmap.audit.AdminAuditOutboxWriter;
import com.techmap.roadmap.config.MongoIndexInitializer;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.*;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.data.mongodb.repository.support.MongoRepositoryFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Community interactions and moderation against a real MongoDB, in a throw-away database this test creates and
 * drops. Enable with COMMUNITY_TEST_MONGO_URI (a local or test server, never a shared environment).
 */
@EnabledIfEnvironmentVariable(named = "COMMUNITY_TEST_MONGO_URI", matches = ".+")
class CommunityInteractionsMongoIntegrationTest {
    MongoClient client;
    MongoTemplate mongo;
    String database;
    CommunityService community;
    CommunityModerationService moderation;
    CommunityPostRepository posts;
    CommunityReplyRepository replies;
    CommunityReportRepository reports;

    void login(String id, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(id, "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @BeforeEach void setUp() {
        database = "community_it_" + UUID.randomUUID().toString().replace("-", "");
        client = MongoClients.create(System.getenv("COMMUNITY_TEST_MONGO_URI"));
        mongo = new MongoTemplate(new SimpleMongoClientDatabaseFactory(client, database));
        new MongoIndexInitializer(mongo).run(null);
        var factory = new MongoRepositoryFactory(mongo);
        posts = factory.getRepository(CommunityPostRepository.class);
        replies = factory.getRepository(CommunityReplyRepository.class);
        reports = factory.getRepository(CommunityReportRepository.class);
        var topics = factory.getRepository(CommunityTopicRepository.class);
        community = new CommunityService(topics, posts, replies, mock(RoadMapRepository.class), mongo,
                factory.getRepository(CommunityReactionRepository.class));
        moderation = new CommunityModerationService(topics, posts, replies, reports, mongo, mock(AdminAuditOutboxWriter.class));
        login("student", "STUDENT");
    }
    @AfterEach void tearDown() {
        SecurityContextHolder.clearContext();
        if (client != null) { client.getDatabase(database).drop(); client.close(); }
    }

    CommunityPost savePost(String author, CommunityModerationStatus status, int day) {
        var p = new CommunityPost();
        p.setTopicId("topic"); p.setAuthorId(author); p.setAuthorName(author); p.setPostType(CommunityPostType.QUESTION);
        p.setTitle("Post " + day); p.setBody("Body"); p.setModerationStatus(status);
        p.setCreatedAt(LocalDateTime.of(2026, 1, 1, 0, 0).plusDays(day)); p.setSubmittedAt(p.getCreatedAt());
        return mongo.save(p);
    }
    CommunityReply saveReply(String postId, String author, long likes, int hour) {
        var r = new CommunityReply();
        r.setPostId(postId); r.setAuthorId(author); r.setAuthorName(author); r.setBody("Reply " + hour);
        r.setLikeCount(likes); r.setCreatedAt(LocalDateTime.of(2026, 1, 1, hour, 0));
        return mongo.save(r);
    }
    Document raw(String collection, String id) {
        return mongo.getCollection(collection).find(new Document("_id", new org.bson.types.ObjectId(id))).first();
    }
    void error(ErrorCode code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(AppException.class, action).getErrorCode());
    }

    @Test void feedListsLegacyAndApprovedPostsOnly() {
        var legacy = savePost("a", null, 1);
        var approved = savePost("a", CommunityModerationStatus.APPROVED, 2);
        savePost("a", CommunityModerationStatus.PENDING, 3);
        savePost("a", CommunityModerationStatus.REJECTED, 4);
        var hidden = savePost("a", CommunityModerationStatus.APPROVED, 5);
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("id").is(hidden.getId())),
                new org.springframework.data.mongodb.core.query.Update().set("hidden", true), CommunityPost.class);
        var deleted = savePost("a", CommunityModerationStatus.APPROVED, 6); deleted.setDeleted(true); mongo.save(deleted);
        var page = community.feed(null, null, "recent", 1, 20);
        assertEquals(List.of(approved.getId(), legacy.getId()), page.getData().stream().map(PostView::id).toList());
        assertEquals(2, page.getTotalElements());
        login("a", "STUDENT");
        assertEquals(5, community.myPosts(null, 1, 20).getTotalElements());
        assertEquals(1, community.myPosts("PENDING", 1, 20).getTotalElements());
        assertEquals(3, community.myPosts("APPROVED", 1, 20).getTotalElements(), "legacy, approved and the approved-but-hidden one");
    }

    @Test void likesAreUniquePerUserAndCountedOnce() {
        var post = savePost("asker", CommunityModerationStatus.APPROVED, 1);
        var reply = saveReply(post.getId(), "lan", 0, 1);
        community.like(CommunityTargetType.REPLY, reply.getId());
        community.like(CommunityTargetType.REPLY, reply.getId());
        assertEquals(1L, ((Number) raw("CommunityReply", reply.getId()).get("like_count")).longValue());
        login("huy", "TEACHER");
        assertEquals(2, community.like(CommunityTargetType.REPLY, reply.getId()).likeCount());
        login("student", "STUDENT");
        assertEquals(1, community.unlike(CommunityTargetType.REPLY, reply.getId()).likeCount());
        assertEquals(1, community.unlike(CommunityTargetType.REPLY, reply.getId()).likeCount());
        var duplicate = new CommunityReaction();
        duplicate.setTargetType(CommunityTargetType.REPLY); duplicate.setTargetId(reply.getId()); duplicate.setUserId("huy");
        assertThrows(DuplicateKeyException.class, () -> mongo.insert(duplicate));
    }

    @Test void mostLikedSortKeepsTiesInTimeOrderAndPagesDoNotOverlap() {
        var post = savePost("asker", CommunityModerationStatus.APPROVED, 1);
        var first = saveReply(post.getId(), "a", 5, 1);
        var low = saveReply(post.getId(), "b", 1, 2);
        var second = saveReply(post.getId(), "c", 5, 3);
        List<String> ids = new ArrayList<>();
        for (int page = 1; page <= 3; page++)
            ids.add(community.listReplies(post.getId(), "liked", page, 1).getData().getFirst().id());
        assertEquals(List.of(first.getId(), second.getId(), low.getId()), ids);
        assertEquals(List.of(second.getId(), low.getId(), first.getId()).size(), 3);
        assertEquals(List.of(second.getId(), low.getId(), first.getId()),
                community.listReplies(post.getId(), "newest", 1, 10).getData().stream().map(ReplyView::id).toList());
    }

    @Test void reportsAreUniqueAndTheQueueGroupsThemByContent() {
        var post = savePost("author", CommunityModerationStatus.APPROVED, 1);
        var reply = saveReply(post.getId(), "lan", 0, 1);
        for (var reporter : List.of("r1", "r2", "r3")) {
            login(reporter, "STUDENT");
            moderation.report(CommunityTargetType.REPLY, reply.getId(), new ReportRequest(
                    reporter.equals("r2") ? CommunityReportReason.OTHER : CommunityReportReason.SPAM, reporter.equals("r2") ? "link farm" : null));
        }
        login("r1", "STUDENT");
        error(ErrorCode.COMMUNITY_REPORT_DUPLICATE, () -> moderation.report(CommunityTargetType.REPLY, reply.getId(),
                new ReportRequest(CommunityReportReason.SPAM, null)));
        moderation.report(CommunityTargetType.POST, post.getId(), new ReportRequest(CommunityReportReason.INAPPROPRIATE, null));
        var queue = moderation.reportQueue("OPEN", 1, 20);
        assertEquals(2, queue.getTotalElements());
        var byTarget = new HashMap<String, ReportGroupView>();
        queue.getData().forEach(g -> byTarget.put(g.targetId(), g));
        var replyGroup = byTarget.get(reply.getId());
        assertEquals(3, replyGroup.reportCount());
        assertEquals(1, replyGroup.reports().stream().filter(i -> i.reason() == CommunityReportReason.OTHER && "link farm".equals(i.note())).count());
        assertEquals("Reply 1", replyGroup.excerpt());
        assertEquals(1, byTarget.get(post.getId()).reportCount());
        assertEquals(1, moderation.reportQueue("OPEN", 1, 1).getData().size());
        assertEquals(2, moderation.reportQueue("OPEN", 1, 1).getTotalPages());
        assertEquals(0, moderation.reportQueue("RESOLVED", 1, 20).getTotalElements());
    }

    @Test void hidingARepliesDropsItFromTheCountAndTheAcceptedAnswerAndRestoreBringsItBack() {
        var post = savePost("asker", CommunityModerationStatus.APPROVED, 1);
        post.setReplyCount(1); post.setAcceptedReplyId(null); mongo.save(post);
        var reply = saveReply(post.getId(), "lan", 0, 1);
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("id").is(post.getId())),
                new org.springframework.data.mongodb.core.query.Update().set("accepted_reply_id", reply.getId()), CommunityPost.class);
        login("r1", "STUDENT");
        moderation.report(CommunityTargetType.REPLY, reply.getId(), new ReportRequest(CommunityReportReason.SPAM, null));
        login("admin", "ADMIN");
        moderation.resolve(CommunityTargetType.REPLY, reply.getId(), ResolveAction.HIDE, "spam");
        assertEquals(true, raw("CommunityReply", reply.getId()).get("hidden"));
        var afterHide = raw("CommunityPost", post.getId());
        assertEquals(0L, ((Number) afterHide.get("reply_count")).longValue());
        assertFalse(afterHide.containsKey("accepted_reply_id"));
        assertEquals("RESOLVED_HIDDEN", mongo.getCollection("CommunityReport").find().first().get("status"));
        assertEquals(1, moderation.reportQueue("RESOLVED", 1, 20).getTotalElements());
        login("other", "STUDENT");
        var seen = community.listReplies(post.getId(), "oldest", 1, 20).getData().getFirst();
        assertTrue(seen.hidden()); assertNull(seen.body()); assertNull(seen.authorId());
        login("admin", "ADMIN");
        moderation.restore(CommunityTargetType.REPLY, reply.getId());
        assertFalse(raw("CommunityReply", reply.getId()).containsKey("hidden"));
        assertEquals(1L, ((Number) raw("CommunityPost", post.getId()).get("reply_count")).longValue());
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> moderation.restore(CommunityTargetType.REPLY, reply.getId()));
    }

    @Test void postReviewRoundTripsThroughMongo() {
        login("asker", "STUDENT");
        var topic = new CommunityTopic(); topic.setName("T"); topic = mongo.save(topic);
        var created = community.createPost(topic.getId(), new PostRequest(CommunityPostType.QUESTION, "How?", "Body", null));
        login("other", "STUDENT");
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> community.readPost(created.id()));
        login("admin", "ADMIN");
        var submission = moderation.submissions(1, 20).getData().getFirst();
        assertEquals(SubmissionKind.NEW, submission.kind());
        moderation.approve(created.id(), submission.submittedAt());
        assertEquals("APPROVED", raw("CommunityPost", created.id()).get("moderation_status"));
        login("other", "STUDENT");
        assertEquals("How?", community.readPost(created.id()).title());

        login("asker", "STUDENT");
        community.editPost(created.id(), new EditPostRequest("How exactly?", "Better body", null));
        login("other", "STUDENT");
        assertEquals("How?", community.readPost(created.id()).title());
        login("admin", "ADMIN");
        var revision = moderation.submissions(1, 20).getData().getFirst();
        assertEquals(SubmissionKind.REVISION, revision.kind());
        assertEquals("How exactly?", revision.title());
        assertEquals("How?", revision.current().title());
        moderation.reject(created.id(), revision.submittedAt(), "Still unclear");
        assertEquals("REJECTED", ((Document) raw("CommunityPost", created.id()).get("pending_revision")).get("status"));
        assertEquals(0, moderation.submissions(1, 20).getTotalElements());
        login("asker", "STUDENT");
        var mine = community.readPost(created.id());
        assertEquals("Still unclear", mine.pendingRevision().rejectionReason());
        community.editPost(created.id(), new EditPostRequest("How exactly, with logs?", "Body with logs", null));
        login("admin", "ADMIN");
        var again = moderation.submissions(1, 20).getData().getFirst();
        error(ErrorCode.COMMUNITY_SUBMISSION_STALE, () -> moderation.approve(created.id(), revision.submittedAt()));
        moderation.approve(created.id(), again.submittedAt());
        var stored = raw("CommunityPost", created.id());
        assertEquals("How exactly, with logs?", stored.get("title"));
        assertFalse(stored.containsKey("pending_revision"));
        assertEquals("APPROVED", stored.get("moderation_status"));
    }

    @Test void aRejectedNewPostCanBeFixedAndResubmitted() {
        login("asker", "STUDENT");
        var topic = new CommunityTopic(); topic.setName("T"); topic = mongo.save(topic);
        var created = community.createPost(topic.getId(), new PostRequest(CommunityPostType.POST, "Draft", "Body", null));
        login("admin", "ADMIN");
        var submission = moderation.submissions(1, 20).getData().getFirst();
        moderation.reject(created.id(), submission.submittedAt(), "Add detail");
        assertEquals("REJECTED", raw("CommunityPost", created.id()).get("moderation_status"));
        login("asker", "STUDENT");
        assertEquals("Add detail", community.readPost(created.id()).rejectionReason());
        community.editPost(created.id(), new EditPostRequest("Draft 2", "More detail", null));
        var stored = raw("CommunityPost", created.id());
        assertEquals("PENDING", stored.get("moderation_status"));
        assertFalse(stored.containsKey("rejection_reason"));
        login("admin", "ADMIN");
        assertEquals(1, moderation.submissions(1, 20).getTotalElements());
    }
}
