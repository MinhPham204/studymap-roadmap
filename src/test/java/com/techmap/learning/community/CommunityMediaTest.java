package com.techmap.learning.community;

import static com.techmap.learning.community.CommunityDtos.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.mongodb.client.result.UpdateResult;
import com.techmap.roadmap.audit.AdminAuditOutboxWriter;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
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

/** media_file_ids: extraction and every write path (add-community-reply-images-and-post-clips task 1.2). */
class CommunityMediaTest {
    static final String A = "6afb1fd75af6e80188a7f8b0", B = "6afb1ffd5af6e80188a7f8b1", CLIP = "6afb20925af6e80188a7f8b2";
    static final LocalDateTime SUBMITTED = LocalDateTime.of(2026, 11, 17, 8, 0, 0);
    CommunityTopicRepository topics = mock(CommunityTopicRepository.class);
    CommunityPostRepository posts = mock(CommunityPostRepository.class);
    CommunityReplyRepository replies = mock(CommunityReplyRepository.class);
    MongoTemplate mongo = mock(MongoTemplate.class);
    CommunityService service = new CommunityService(topics, posts, replies, mock(RoadMapRepository.class), mongo,
            mock(CommunityReactionRepository.class));
    CommunityModerationService moderation = new CommunityModerationService(topics, posts, replies,
            mock(CommunityReportRepository.class), mongo, mock(AdminAuditOutboxWriter.class));

    static String img(String id) { return "<img src=\"/storage/file/" + id + "/access\">"; }
    void login(String id, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(id, "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
    @BeforeEach void setup() {
        login("student", "STUDENT");
        var topic = new CommunityTopic(); topic.setId("topic");
        when(topics.findByIdAndDeletedFalse("topic")).thenReturn(Optional.of(topic));
        when(posts.save(any())).thenAnswer(i -> { CommunityPost p = i.getArgument(0); p.setId("post"); return p; });
        when(replies.save(any())).thenAnswer(i -> { CommunityReply r = i.getArgument(0); r.setId("reply"); return r; });
        when(mongo.updateFirst(any(Query.class), any(Update.class), any(Class.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    // ---- extraction ----
    @Test void imagesAreCollectedInOrderDistinctAndLowerCased() {
        String body = "<p>x</p>" + img(A) + img(B.toUpperCase()) + img(A);
        assertEquals(List.of(A, B), CommunityMedia.fileIds(body, CommunityBodyFormat.HTML));
    }
    @Test void clipIdFollowsTheImagesAndBlankOrDuplicateExtrasAreIgnored() {
        assertEquals(List.of(A, CLIP), CommunityMedia.fileIds(img(A), CommunityBodyFormat.HTML, CLIP, A, "", null));
        assertEquals(List.of(CLIP), CommunityMedia.fileIds("<p>no image</p>", CommunityBodyFormat.HTML, CLIP));
    }
    @Test void onlyStorageAccessPathsCountAndPlainBodiesHaveNone() {
        String body = "<img src=\"https://evil.example/x.png\"><img src=\"/storage/file/123/access\">"
                + "<img src=\"/storage/file/" + A + "/download\"><img src=\"data:image/png;base64,AAAA\">";
        assertEquals(List.of(), CommunityMedia.fileIds(body, CommunityBodyFormat.HTML));
        assertEquals(List.of(), CommunityMedia.fileIds(img(A), CommunityBodyFormat.PLAIN));
        assertEquals(List.of(), CommunityMedia.fileIds(null, CommunityBodyFormat.HTML));
    }
    @Test void oldDocumentsWithoutTheFieldReadAsAbsent() {
        assertNull(new CommunityPost().getMediaFileIds());
        assertNull(new CommunityReply().getMediaFileIds());
        assertNull(new CommunityPendingRevision().getMediaFileIds());
    }

    // ---- write paths ----
    @Test void creatingAPostStoresTheImageIds() {
        service.createPost("topic", new PostRequest(CommunityPostType.POST, "T", "<p>Hi</p>" + img(A) + img(B), null, CommunityBodyFormat.HTML));
        var saved = ArgumentCaptor.forClass(CommunityPost.class);
        verify(posts).save(saved.capture());
        assertEquals(List.of(A, B), saved.getValue().getMediaFileIds());
    }
    @Test void aPostWithoutImagesStoresAnEmptyList() {
        service.createPost("topic", new PostRequest(CommunityPostType.POST, "T", "Plain", null));
        var saved = ArgumentCaptor.forClass(CommunityPost.class);
        verify(posts).save(saved.capture());
        assertEquals(List.of(), saved.getValue().getMediaFileIds());
    }
    CommunityPost owned(CommunityModerationStatus status) {
        var p = new CommunityPost(); p.setId("post"); p.setAuthorId("student"); p.setTopicId("topic"); p.setTitle("Old");
        p.setBody("Old"); p.setBodyFormat(CommunityBodyFormat.PLAIN); p.setModerationStatus(status); p.setSubmittedAt(SUBMITTED);
        when(posts.findByIdAndDeletedFalse("post")).thenReturn(Optional.of(p));
        return p;
    }
    Document setFields(Update update) { return (Document) update.getUpdateObject().get("$set"); }
    @Test void editingAPendingPostRewritesMediaIdsOnTheMainFields() {
        owned(CommunityModerationStatus.PENDING);
        service.editPost("post", new EditPostRequest("T", "<p>x</p>" + img(B), null, CommunityBodyFormat.HTML));
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), update.capture(), eq(CommunityPost.class));
        assertEquals(List.of(B), setFields(update.getValue()).get("media_file_ids"));
    }
    @Test void editingAnApprovedPostPutsMediaIdsOnlyInThePendingRevision() {
        owned(CommunityModerationStatus.APPROVED);
        service.editPost("post", new EditPostRequest("T", "<p>x</p>" + img(B), null, CommunityBodyFormat.HTML));
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), update.capture(), eq(CommunityPost.class));
        var fields = setFields(update.getValue());
        assertFalse(fields.containsKey("media_file_ids"));
        assertEquals(List.of(B), ((CommunityPendingRevision) fields.get("pending_revision")).getMediaFileIds());
    }
    @Test void approvingARevisionPromotesItsMediaIds() {
        login("admin", "ADMIN");
        var p = owned(CommunityModerationStatus.APPROVED);
        var revision = new CommunityPendingRevision();
        revision.setTitle("New"); revision.setBody("<p>x</p>" + img(B)); revision.setBodyFormat(CommunityBodyFormat.HTML);
        revision.setMediaFileIds(List.of(B)); revision.setSubmittedAt(SUBMITTED.plusMinutes(1));
        revision.setStatus(CommunityModerationStatus.PENDING);
        p.setPendingRevision(revision);
        moderation.approve("post", SUBMITTED.plusMinutes(1));
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), update.capture(), eq(CommunityPost.class));
        assertEquals(List.of(B), setFields(update.getValue()).get("media_file_ids"));
    }
    @Test void aRevisionCreatedBeforeTheFieldExistedIsRecomputedFromItsBody() {
        login("admin", "ADMIN");
        var p = owned(CommunityModerationStatus.APPROVED);
        var revision = new CommunityPendingRevision();
        revision.setTitle("New"); revision.setBody(img(A)); revision.setBodyFormat(CommunityBodyFormat.HTML);
        revision.setSubmittedAt(SUBMITTED.plusMinutes(1)); revision.setStatus(CommunityModerationStatus.PENDING);
        p.setPendingRevision(revision);
        moderation.approve("post", SUBMITTED.plusMinutes(1));
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), update.capture(), eq(CommunityPost.class));
        assertEquals(List.of(A), setFields(update.getValue()).get("media_file_ids"));
    }
    @Test void repliesStoreMediaIdsOnCreateAndEdit() {
        var post = owned(CommunityModerationStatus.APPROVED);
        post.setAuthorId("asker");
        service.createReply("post", new ReplyRequest("<p>plain</p>", CommunityBodyFormat.HTML, null));
        var saved = ArgumentCaptor.forClass(CommunityReply.class);
        verify(replies).save(saved.capture());
        assertEquals(List.of(), saved.getValue().getMediaFileIds());

        var existing = new CommunityReply(); existing.setId("reply"); existing.setPostId("post"); existing.setAuthorId("student");
        existing.setBody("old"); existing.setBodyFormat(CommunityBodyFormat.PLAIN);
        when(replies.findByIdAndDeletedFalse("reply")).thenReturn(Optional.of(existing));
        service.editReply("reply", new ReplyRequest("<p>x</p>", CommunityBodyFormat.HTML, null));
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), update.capture(), eq(CommunityReply.class));
        assertEquals(List.of(), setFields(update.getValue()).get("media_file_ids"));
    }
    @Test void aReplyWithImagesStoresTheirIdsAndFourImagesAreRejected() {
        var post = owned(CommunityModerationStatus.APPROVED);
        post.setAuthorId("asker");
        service.createReply("post", new ReplyRequest("<p>Screenshot</p>" + img(A) + img(B), CommunityBodyFormat.HTML, null));
        var saved = ArgumentCaptor.forClass(CommunityReply.class);
        verify(replies).save(saved.capture());
        assertEquals(List.of(A, B), saved.getValue().getMediaFileIds());
        assertTrue(saved.getValue().getBody().contains("/storage/file/" + A + "/access"));

        String four = "<p>x</p>" + img(A) + img(B) + img(CLIP) + img("6afb20925af6e80188a7f8b3");
        var error = assertThrows(com.techmap.shared.exception.AppException.class,
                () -> service.createReply("post", new ReplyRequest(four, CommunityBodyFormat.HTML, null)));
        assertEquals(com.techmap.shared.exception.ErrorCode.METHOD_ARGUMENT_NOT_VALID, error.getErrorCode());
        verify(replies, times(1)).save(any());
    }
}
