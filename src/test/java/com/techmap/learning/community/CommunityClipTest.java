package com.techmap.learning.community;

import static com.techmap.learning.community.CommunityDtos.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.mongodb.client.result.UpdateResult;
import com.techmap.roadmap.audit.AdminAuditOutboxWriter;
import com.techmap.roadmap.grpc.client.IStorageGrpcClient;
import com.techmap.roadmap.grpc.client.IStorageGrpcClient.FileInfo;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.*;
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

/** Post clip (add-community-reply-images-and-post-clips tasks 3.1 and 3.2): validation, storage and review of the clip. */
class CommunityClipTest {
    static final String CLIP = "6afb20925af6e80188a7f8b2", OTHER = "6afb20925af6e80188a7f8b3", IMAGE = "6afb1fd75af6e80188a7f8b0";
    static final long MB = 1024L * 1024;
    static final LocalDateTime SUBMITTED = LocalDateTime.of(2026, 11, 17, 8, 0, 0);
    CommunityTopicRepository topics = mock(CommunityTopicRepository.class);
    CommunityPostRepository posts = mock(CommunityPostRepository.class);
    CommunityReplyRepository replies = mock(CommunityReplyRepository.class);
    MongoTemplate mongo = mock(MongoTemplate.class);
    IStorageGrpcClient storage = mock(IStorageGrpcClient.class);
    CommunityService service = new CommunityService(topics, posts, replies, mock(RoadMapRepository.class), mongo,
            mock(CommunityReactionRepository.class));
    CommunityModerationService moderation = new CommunityModerationService(topics, posts, replies,
            mock(CommunityReportRepository.class), mongo, mock(AdminAuditOutboxWriter.class));

    static String img(String id) { return "<img src=\"/storage/file/" + id + "/access\">"; }
    void login(String id, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(id, "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
    static FileInfo clip(String owner, String type, long size, long millis) { return new FileInfo(true, owner, type, size, millis); }
    void storageHas(String id, FileInfo info) { when(storage.getFileInfo(id)).thenReturn(info); }

    @BeforeEach void setup() {
        login("student", "STUDENT");
        service.setStorage(storage);
        var topic = new CommunityTopic(); topic.setId("topic");
        when(topics.findByIdAndDeletedFalse("topic")).thenReturn(Optional.of(topic));
        when(posts.save(any())).thenAnswer(i -> { CommunityPost p = i.getArgument(0); p.setId("post"); return p; });
        when(mongo.updateFirst(any(Query.class), any(Update.class), any(Class.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
        storageHas(CLIP, clip("student", "video/mp4", 25 * MB, 40_000));
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    PostRequest create(String videoFileId) {
        return new PostRequest(CommunityPostType.POST, "T", "<p>Hi</p>" + img(IMAGE), null, CommunityBodyFormat.HTML, videoFileId);
    }
    void rejected(String reason, String videoFileId) {
        var error = assertThrows(AppException.class, () -> service.createPost("topic", create(videoFileId)));
        assertEquals(ErrorCode.COMMUNITY_VIDEO_INVALID, error.getErrorCode());
        assertEquals(reason, error.getDetail());
        verify(posts, never()).save(any());
    }

    // ---- 3.1 creating ----
    @Test void aValidClipIsStoredFromWhatStorageSaysAndAddedToTheMediaIds() {
        var view = service.createPost("topic", create(CLIP.toUpperCase()));
        var saved = ArgumentCaptor.forClass(CommunityPost.class);
        verify(posts).save(saved.capture());
        var video = saved.getValue().getVideo();
        assertEquals(CLIP, video.getFileId());
        assertEquals("video/mp4", video.getContentType());
        assertEquals(25 * MB, video.getSize());
        assertEquals(40_000, video.getDurationMillis());
        assertEquals(List.of(IMAGE, CLIP), saved.getValue().getMediaFileIds());
        assertEquals(CLIP, view.video().fileId());
        assertEquals(CommunityModerationStatus.PENDING, saved.getValue().getModerationStatus());
    }
    @Test void limitsAreInclusive() {
        storageHas(CLIP, clip("student", "video/mp4", 50 * MB, 60_000));
        assertDoesNotThrow(() -> service.createPost("topic", create(CLIP)));
    }
    @Test void everyReasonForRefusingAClip() {
        storageHas(CLIP, clip("student", "video/mp4", 60 * MB, 40_000)); rejected("TOO_LARGE", CLIP);
        storageHas(CLIP, clip("student", "video/mp4", 25 * MB, 75_000)); rejected("TOO_LONG", CLIP);
        storageHas(CLIP, clip("student", "video/mp4", 25 * MB, 0)); rejected("UNREADABLE", CLIP);
        storageHas(CLIP, clip("student", "video/webm", 25 * MB, 40_000)); rejected("UNSUPPORTED_TYPE", CLIP);
        storageHas(CLIP, clip("student", "image/png", MB, 0)); rejected("UNSUPPORTED_TYPE", CLIP);
        storageHas(CLIP, clip("someone-else", "video/mp4", 25 * MB, 40_000)); rejected("NOT_OWNER", CLIP);
        storageHas(CLIP, new FileInfo(false, "", "", 0, 0)); rejected("NOT_FOUND", CLIP);
        rejected("NOT_FOUND", "not-a-file-id");
    }
    @Test void anUnreachableStorageRejectsTheClipInsteadOfTrustingIt() {
        when(storage.getFileInfo(OTHER)).thenReturn(null);
        rejected("UNREADABLE", OTHER);
        service.setStorage(null);
        rejected("UNREADABLE", CLIP);
    }
    @Test void clientsThatDoNotSendAClipAreUnchanged() {
        service.createPost("topic", create(null));
        service.createPost("topic", create(""));
        service.createPost("topic", new PostRequest(CommunityPostType.POST, "T", "Plain", null));
        var saved = ArgumentCaptor.forClass(CommunityPost.class);
        verify(posts, times(3)).save(saved.capture());
        saved.getAllValues().forEach(p -> assertNull(p.getVideo()));
        verifyNoInteractions(storage);
    }

    // ---- 3.1 editing ----
    CommunityPost owned(CommunityModerationStatus status, CommunityVideo video) {
        var p = new CommunityPost(); p.setId("post"); p.setAuthorId("student"); p.setTopicId("topic"); p.setTitle("Old");
        p.setBody("Old"); p.setBodyFormat(CommunityBodyFormat.PLAIN); p.setModerationStatus(status); p.setSubmittedAt(SUBMITTED);
        p.setVideo(video);
        when(posts.findByIdAndDeletedFalse("post")).thenReturn(Optional.of(p));
        return p;
    }
    static CommunityVideo video(String id) { return CommunityVideo.of(id, "video/mp4", 25 * MB, 40_000); }
    Update lastUpdate() {
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo, atLeastOnce()).updateFirst(any(Query.class), update.capture(), eq(CommunityPost.class));
        return update.getValue();
    }
    Document set(Update update) { return (Document) update.getUpdateObject().get("$set"); }
    Document unset(Update update) { return (Document) update.getUpdateObject().get("$unset"); }

    @Test void editingAPendingPostWithoutTheFieldKeepsItsClip() {
        owned(CommunityModerationStatus.PENDING, video(CLIP));
        service.editPost("post", new EditPostRequest("T", "<p>x</p>", null, CommunityBodyFormat.HTML));
        var update = lastUpdate();
        assertEquals(CLIP, ((CommunityVideo) set(update).get("video")).getFileId());
        assertFalse(unset(update) != null && unset(update).containsKey("video"));
        assertEquals(List.of(CLIP), set(update).get("media_file_ids"));
    }
    @Test void editingAPendingPostCanSetAClipRemoveItOrKeepTheSameOne() {
        owned(CommunityModerationStatus.PENDING, null);
        service.editPost("post", new EditPostRequest("T", "<p>x</p>", null, CommunityBodyFormat.HTML, CLIP));
        assertEquals(CLIP, ((CommunityVideo) set(lastUpdate()).get("video")).getFileId());

        reset(mongo);
        when(mongo.updateFirst(any(Query.class), any(Update.class), any(Class.class))).thenReturn(UpdateResult.acknowledged(1, 1L, null));
        owned(CommunityModerationStatus.PENDING, video(CLIP));
        service.editPost("post", new EditPostRequest("T", "<p>x</p>", null, CommunityBodyFormat.HTML, ""));
        var removed = lastUpdate();
        assertTrue(unset(removed).containsKey("video"));
        assertEquals(List.of(), set(removed).get("media_file_ids"));
    }
    @Test void anApprovedPostsClipOnlyChangesThroughAPendingRevision() {
        owned(CommunityModerationStatus.APPROVED, video(CLIP));
        storageHas(OTHER, clip("student", "video/mp4", 10 * MB, 20_000));
        service.editPost("post", new EditPostRequest("T", "<p>x</p>", null, CommunityBodyFormat.HTML, OTHER));
        var fields = set(lastUpdate());
        assertFalse(fields.containsKey("video"));
        var revision = (CommunityPendingRevision) fields.get("pending_revision");
        assertEquals(OTHER, revision.getVideo().getFileId());
        assertTrue(revision.getVideoChanged());
        assertEquals(List.of(OTHER), revision.getMediaFileIds());
    }
    @Test void aRevisionThatKeepsTheClipIsNotMarkedChangedAndRemovingItIsAChange() {
        owned(CommunityModerationStatus.APPROVED, video(CLIP));
        service.editPost("post", new EditPostRequest("T", "<p>x</p>", null, CommunityBodyFormat.HTML));
        var kept = (CommunityPendingRevision) set(lastUpdate()).get("pending_revision");
        assertEquals(CLIP, kept.getVideo().getFileId());
        assertFalse(kept.getVideoChanged());
        assertEquals(List.of(CLIP), kept.getMediaFileIds());

        reset(mongo);
        when(mongo.updateFirst(any(Query.class), any(Update.class), any(Class.class))).thenReturn(UpdateResult.acknowledged(1, 1L, null));
        owned(CommunityModerationStatus.APPROVED, video(CLIP));
        service.editPost("post", new EditPostRequest("T", "<p>x</p>", null, CommunityBodyFormat.HTML, ""));
        var removed = (CommunityPendingRevision) set(lastUpdate()).get("pending_revision");
        assertNull(removed.getVideo());
        assertTrue(removed.getVideoChanged());
        assertEquals(List.of(), removed.getMediaFileIds());
    }
    @Test void editingARevisionAlreadyWaitingBuildsOnItsClipNotThePostsClip() {
        var post = owned(CommunityModerationStatus.APPROVED, video(CLIP));
        var waiting = new CommunityPendingRevision();
        waiting.setTitle("W"); waiting.setBody("W"); waiting.setBodyFormat(CommunityBodyFormat.PLAIN); waiting.setSubmittedAt(SUBMITTED.plusMinutes(1));
        waiting.setStatus(CommunityModerationStatus.PENDING); waiting.setVideo(video(OTHER)); waiting.setVideoChanged(true);
        post.setPendingRevision(waiting);
        service.editPost("post", new EditPostRequest("T", "<p>x</p>", null, CommunityBodyFormat.HTML));
        var revision = (CommunityPendingRevision) set(lastUpdate()).get("pending_revision");
        assertEquals(OTHER, revision.getVideo().getFileId());
        assertTrue(revision.getVideoChanged());
        verify(storage, never()).getFileInfo(OTHER);
    }
    @Test void theAuthorSeesTheProposedClipOfTheirRevisionAndReadersSeeTheCurrentOne() {
        var post = owned(CommunityModerationStatus.APPROVED, video(CLIP));
        var waiting = new CommunityPendingRevision();
        waiting.setTitle("W"); waiting.setBody("W"); waiting.setBodyFormat(CommunityBodyFormat.PLAIN); waiting.setSubmittedAt(SUBMITTED.plusMinutes(1));
        waiting.setStatus(CommunityModerationStatus.PENDING); waiting.setVideo(video(OTHER)); waiting.setVideoChanged(true);
        post.setPendingRevision(waiting);
        var mine = service.readPost("post");
        assertEquals(CLIP, mine.video().fileId());
        assertEquals(OTHER, mine.pendingRevision().video().fileId());
        assertTrue(mine.pendingRevision().videoChanged());
        login("reader", "STUDENT");
        var other = service.readPost("post");
        assertEquals(CLIP, other.video().fileId());
        assertNull(other.pendingRevision());
    }

    // ---- 3.2 review ----
    CommunityPendingRevision waiting(CommunityPost post, CommunityVideo proposed, boolean changed, List<String> media) {
        var revision = new CommunityPendingRevision();
        revision.setTitle("New"); revision.setBody("New"); revision.setBodyFormat(CommunityBodyFormat.PLAIN);
        revision.setSubmittedAt(SUBMITTED.plusMinutes(1)); revision.setStatus(CommunityModerationStatus.PENDING);
        revision.setVideo(proposed); revision.setVideoChanged(changed); revision.setMediaFileIds(media);
        post.setPendingRevision(revision);
        return revision;
    }
    @Test void approvingARevisionAppliesAChangedClip() {
        login("admin", "ADMIN");
        var post = owned(CommunityModerationStatus.APPROVED, video(CLIP));
        waiting(post, video(OTHER), true, List.of(OTHER));
        moderation.approve("post", SUBMITTED.plusMinutes(1));
        var update = lastUpdate();
        assertEquals(OTHER, ((CommunityVideo) set(update).get("video")).getFileId());
        assertEquals(List.of(OTHER), set(update).get("media_file_ids"));
    }
    @Test void approvingARevisionThatRemovesTheClipUnsetsIt() {
        login("admin", "ADMIN");
        var post = owned(CommunityModerationStatus.APPROVED, video(CLIP));
        waiting(post, null, true, List.of());
        moderation.approve("post", SUBMITTED.plusMinutes(1));
        var update = lastUpdate();
        assertTrue(unset(update).containsKey("video"));
        assertFalse(set(update).containsKey("video"));
        assertEquals(List.of(), set(update).get("media_file_ids"));
    }
    @Test void approvingARevisionThatKeepsTheClipLeavesTheVideoFieldAlone() {
        login("admin", "ADMIN");
        var post = owned(CommunityModerationStatus.APPROVED, video(CLIP));
        waiting(post, video(CLIP), false, List.of(CLIP));
        moderation.approve("post", SUBMITTED.plusMinutes(1));
        var update = lastUpdate();
        assertFalse(set(update).containsKey("video"));
        assertFalse(unset(update).containsKey("video"));
        assertEquals(List.of(CLIP), set(update).get("media_file_ids"));
    }
    @Test void aRevisionWrittenBeforeClipsExistedKeepsTheCurrentClipInTheMediaIds() {
        login("admin", "ADMIN");
        var post = owned(CommunityModerationStatus.APPROVED, video(CLIP));
        var legacy = waiting(post, null, false, null);
        legacy.setVideoChanged(null);
        moderation.approve("post", SUBMITTED.plusMinutes(1));
        var update = lastUpdate();
        assertFalse(unset(update).containsKey("video"));
        assertEquals(List.of(CLIP), set(update).get("media_file_ids"));
    }
    @Test void rejectingARevisionNeverTouchesTheCurrentClip() {
        login("admin", "ADMIN");
        var post = owned(CommunityModerationStatus.APPROVED, video(CLIP));
        waiting(post, video(OTHER), true, List.of(OTHER));
        moderation.reject("post", SUBMITTED.plusMinutes(1), "Not suitable");
        var update = lastUpdate();
        assertTrue(set(update).keySet().stream().noneMatch(key -> key.equals("video") || key.equals("media_file_ids")));
        assertTrue(unset(update) == null || !unset(update).containsKey("video"));
    }
}
