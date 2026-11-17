package com.techmap.learning.community;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

/** Decision rules of the Community file-access check (task 1.3); query semantics are covered by the Mongo IT. */
class CommunityFileAccessTest {
    static final String FILE = "6afb1fd75af6e80188a7f8b0";
    MongoTemplate mongo = mock(MongoTemplate.class);
    CommunityFileAccess access = new CommunityFileAccess(mongo);
    List<CommunityPost> postsFound = new ArrayList<>();
    List<CommunityReply> repliesFound = new ArrayList<>();
    CommunityPost parent;

    CommunityPost post(CommunityModerationStatus status, boolean hidden) {
        var p = new CommunityPost(); p.setId("post"); p.setAuthorId("author"); p.setModerationStatus(status);
        p.setHidden(hidden ? true : null); p.setBody("body"); p.setMediaFileIds(List.of(FILE));
        return p;
    }
    CommunityReply reply(boolean hidden) {
        var r = new CommunityReply(); r.setId("reply"); r.setPostId("post"); r.setAuthorId("replier");
        r.setHidden(hidden ? true : null); r.setMediaFileIds(List.of(FILE));
        return r;
    }
    @BeforeEach void setup() {
        when(mongo.find(any(Query.class), eq(CommunityPost.class))).thenAnswer(i -> postsFound);
        when(mongo.find(any(Query.class), eq(CommunityReply.class))).thenAnswer(i -> repliesFound);
        when(mongo.findById(eq("post"), eq(CommunityPost.class))).thenAnswer(i -> parent);
    }

    @Test void approvedVisiblePostIsOpenToGuestsAndEveryone() {
        postsFound.add(post(CommunityModerationStatus.APPROVED, false));
        assertTrue(access.canAccess(FILE, null));
        assertTrue(access.canAccess(FILE, ""));
        assertTrue(access.canAccess(FILE, "someone"));
    }
    @Test void legacyPostWithoutStatusCountsAsApproved() {
        postsFound.add(post(null, false));
        assertTrue(access.canAccess(FILE, null));
    }
    @Test void pendingAndRejectedPostsAreOnlyForTheirAuthor() {
        for (var status : List.of(CommunityModerationStatus.PENDING, CommunityModerationStatus.REJECTED)) {
            postsFound.clear(); postsFound.add(post(status, false));
            assertFalse(access.canAccess(FILE, null), status.name());
            assertFalse(access.canAccess(FILE, "someone"), status.name());
            assertTrue(access.canAccess(FILE, "author"), status.name());
        }
    }
    @Test void hiddenPostIsOnlyForItsAuthor() {
        postsFound.add(post(CommunityModerationStatus.APPROVED, true));
        assertFalse(access.canAccess(FILE, null));
        assertFalse(access.canAccess(FILE, "someone"));
        assertTrue(access.canAccess(FILE, "author"));
    }
    @Test void aFileOnlyInAPendingRevisionIsForTheAuthorWhileTheApprovedVersionStaysPublic() {
        var p = post(CommunityModerationStatus.APPROVED, false);
        p.setMediaFileIds(List.of());
        var revision = new CommunityPendingRevision(); revision.setMediaFileIds(List.of(FILE));
        p.setPendingRevision(revision);
        postsFound.add(p);
        assertFalse(access.canAccess(FILE, null));
        assertFalse(access.canAccess(FILE, "someone"));
        assertTrue(access.canAccess(FILE, "author"));
    }
    @Test void legacyPostWithoutMediaIdsMatchesByItsBodyPath() {
        var p = post(CommunityModerationStatus.APPROVED, false);
        p.setMediaFileIds(null); p.setBody("<p>x</p><img src=\"/storage/file/" + FILE + "/access\">");
        postsFound.add(p);
        assertTrue(access.canAccess(FILE, null));
        p.setBody("<p>no image</p>");
        assertFalse(access.canAccess(FILE, null));
    }
    @Test void aPostThatDoesNotReferenceTheFileGrantsNothing() {
        var p = post(CommunityModerationStatus.APPROVED, false);
        p.setMediaFileIds(List.of("6afb20925af6e80188a7f8b2"));
        postsFound.add(p);
        assertFalse(access.canAccess(FILE, "author"));
    }
    @Test void replyImageFollowsTheReplyAndItsPostVisibility() {
        repliesFound.add(reply(false));
        parent = post(CommunityModerationStatus.APPROVED, false);
        assertTrue(access.canAccess(FILE, null));

        parent = post(CommunityModerationStatus.PENDING, false);
        assertFalse(access.canAccess(FILE, "someone"));
        assertTrue(access.canAccess(FILE, "replier"));

        parent = post(CommunityModerationStatus.APPROVED, true);
        assertFalse(access.canAccess(FILE, null));

        parent = null;
        assertFalse(access.canAccess(FILE, "replier"));
        parent = post(CommunityModerationStatus.APPROVED, false); parent.setDeleted(true);
        assertFalse(access.canAccess(FILE, "replier"));
    }
    @Test void hiddenReplyImageIsOnlyForItsAuthor() {
        repliesFound.add(reply(true));
        parent = post(CommunityModerationStatus.APPROVED, false);
        assertFalse(access.canAccess(FILE, null));
        assertFalse(access.canAccess(FILE, "someone"));
        assertTrue(access.canAccess(FILE, "replier"));
    }
    @Test void invalidOrMissingFileIdsAreRefusedWithoutQuerying() {
        for (String bad : new String[]{null, "", "123", "not-a-24-char-hex-file-id!", FILE + "0"}) assertFalse(access.canAccess(bad, "author"));
        verifyNoInteractions(mongo);
    }
    @Test void uppercaseFileIdsAreNormalised() {
        postsFound.add(post(CommunityModerationStatus.APPROVED, false));
        assertTrue(access.canAccess(FILE.toUpperCase(), null));
    }
    @Test void databaseFailuresPropagateSoTheGrpcLayerCanFailClosed() {
        when(mongo.find(any(Query.class), eq(CommunityPost.class))).thenThrow(new IllegalStateException("mongo down"));
        assertThrows(IllegalStateException.class, () -> access.canAccess(FILE, "author"));
    }
}
