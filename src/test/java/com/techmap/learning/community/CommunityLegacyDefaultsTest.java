package com.techmap.learning.community;

import static org.junit.jupiter.api.Assertions.*;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;

/** Documents written before the review, like, quote and report fields existed must still map with safe defaults. */
class CommunityLegacyDefaultsTest {
    final MappingMongoConverter converter = converter();

    static MappingMongoConverter converter() {
        var conversions = new MongoCustomConversions(java.util.List.of());
        var context = new MongoMappingContext();
        context.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        context.afterPropertiesSet();
        var converter = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, context);
        converter.setCustomConversions(conversions);
        converter.afterPropertiesSet();
        return converter;
    }

    @Test void oldPostsReadAsApprovedWithZeroCountsAndNoLabels() {
        var post = converter.read(CommunityPost.class, new Document("_id", new ObjectId()).append("topic_id", "t")
                .append("author_id", "a").append("title", "Old").append("body", "Body").append("reply_count", 2L)
                .append("deleted", false));
        assertNull(post.getModerationStatus());
        assertTrue(post.approved());
        assertFalse(post.hiddenByModerator());
        assertEquals(0, post.getLikeCount());
        assertNull(post.getAcceptedReplyId());
        assertNull(post.getAuthorRole());
        assertNull(post.getPendingRevision());
        assertNull(post.getRejectionReason());
        assertEquals(2, post.getReplyCount());
    }

    @Test void oldRepliesReadAsPlainTextWithNoQuoteLikeOrLabel() {
        var reply = converter.read(CommunityReply.class, new Document("_id", new ObjectId()).append("post_id", "p")
                .append("author_id", "a").append("body", "<b>x</b>").append("deleted", false));
        assertNull(reply.getBodyFormat());
        assertEquals(0, reply.getLikeCount());
        assertNull(reply.getQuotedReplyId());
        assertNull(reply.getAuthorRole());
        assertFalse(reply.hiddenByModerator());
    }

    @Test void newFieldsRoundTripWithTheDocumentedNames() {
        var post = new CommunityPost();
        post.setModerationStatus(CommunityModerationStatus.PENDING); post.setLikeCount(3); post.setAcceptedReplyId("r");
        post.setAuthorRole(CommunityAuthorRole.TEACHER); post.setHidden(true);
        var revision = new CommunityPendingRevision();
        revision.setTitle("T"); revision.setStatus(CommunityModerationStatus.REJECTED); revision.setRejectionReason("why");
        post.setPendingRevision(revision);
        var document = new Document();
        converter.write(post, document);
        assertEquals("PENDING", document.get("moderation_status"));
        assertEquals(3L, document.get("like_count"));
        assertEquals("r", document.get("accepted_reply_id"));
        assertEquals("TEACHER", document.get("author_role"));
        assertEquals(true, document.get("hidden"));
        var stored = (Document) document.get("pending_revision");
        assertEquals("REJECTED", stored.get("status"));
        assertEquals("why", stored.get("rejection_reason"));
        var back = converter.read(CommunityPost.class, document);
        assertEquals("T", back.getPendingRevision().getTitle());
        assertTrue(back.hiddenByModerator());
    }
}
