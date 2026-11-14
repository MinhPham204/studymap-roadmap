package com.techmap.learning.community;

import static com.techmap.learning.community.CommunityDtos.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.mongodb.client.result.UpdateResult;
import com.techmap.roadmap.audit.AdminAuditOutboxWriter;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.time.LocalDateTime;
import java.util.*;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/** Reports, post review and report handling (groups 1b and 5). */
class CommunityModerationServiceTest {
    CommunityTopicRepository topics = mock(CommunityTopicRepository.class);
    CommunityPostRepository posts = mock(CommunityPostRepository.class);
    CommunityReplyRepository replies = mock(CommunityReplyRepository.class);
    CommunityReportRepository reports = mock(CommunityReportRepository.class);
    MongoTemplate mongo = mock(MongoTemplate.class);
    AdminAuditOutboxWriter audit = mock(AdminAuditOutboxWriter.class);
    CommunityModerationService service = new CommunityModerationService(topics, posts, replies, reports, mongo, audit);
    CommunityPost post;
    CommunityReply reply;
    static final LocalDateTime SUBMITTED = LocalDateTime.of(2026, 11, 13, 9, 30, 0, 123_000_000);

    void login(String id, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(id, "",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
    void error(ErrorCode code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(AppException.class, action).getErrorCode());
    }
    UpdateResult modified(long count) { return UpdateResult.acknowledged(count, count, null); }

    @BeforeEach void setup() {
        login("reporter", "STUDENT");
        post = new CommunityPost(); post.setId("post"); post.setAuthorId("author"); post.setTopicId("topic");
        post.setTitle("Title"); post.setBody("<p>Body</p>"); post.setBodyFormat(CommunityBodyFormat.HTML);
        reply = new CommunityReply(); reply.setId("reply"); reply.setPostId("post"); reply.setAuthorId("lan");
        reply.setBody("Reply body");
        when(posts.findByIdAndDeletedFalse("post")).thenAnswer(i -> Optional.of(post));
        when(posts.findById("post")).thenAnswer(i -> Optional.of(post));
        when(replies.findByIdAndDeletedFalse("reply")).thenAnswer(i -> Boolean.TRUE.equals(reply.getDeleted()) ? Optional.empty() : Optional.of(reply));
        when(replies.findById("reply")).thenAnswer(i -> Optional.of(reply));
        when(mongo.updateFirst(any(Query.class), any(Update.class), any(Class.class))).thenReturn(modified(1));
        when(mongo.updateMulti(any(Query.class), any(Update.class), any(Class.class))).thenReturn(modified(3));
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    // ---- reporting (5.1) ----
    @Test void validReportIsStoredOpenWithPlainNote() {
        service.report(CommunityTargetType.REPLY, "reply", new ReportRequest(CommunityReportReason.SPAM, "  <b>ads</b>  "));
        var saved = ArgumentCaptor.forClass(CommunityReport.class);
        verify(reports).insert(saved.capture());
        var report = saved.getValue();
        assertEquals(CommunityReportStatus.OPEN, report.getStatus());
        assertEquals("reporter", report.getReporterId());
        assertEquals("post", report.getPostId());
        assertEquals("<b>ads</b>", report.getNote());
        assertNotNull(report.getCreatedAt());
    }
    @Test void otherNeedsANoteAndNotesAreCapped() {
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.report(CommunityTargetType.POST, "post", new ReportRequest(CommunityReportReason.OTHER, "  ")));
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.report(CommunityTargetType.POST, "post", new ReportRequest(CommunityReportReason.OTHER, null)));
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.report(CommunityTargetType.POST, "post", new ReportRequest(CommunityReportReason.SPAM, "x".repeat(501))));
        assertDoesNotThrow(() -> service.report(CommunityTargetType.POST, "post", new ReportRequest(CommunityReportReason.SPAM, "x".repeat(500))));
        verify(reports, times(1)).insert(any(CommunityReport.class));
    }
    @Test void guestsCannotReport() {
        SecurityContextHolder.clearContext();
        error(ErrorCode.UNAUTHENTICATED, () -> service.report(CommunityTargetType.POST, "post", new ReportRequest(CommunityReportReason.SPAM, null)));
    }
    @Test void aSecondReportOfTheSameContentIsRefused() {
        when(reports.existsByTargetTypeAndTargetIdAndReporterId(CommunityTargetType.POST, "post", "reporter")).thenReturn(true);
        error(ErrorCode.COMMUNITY_REPORT_DUPLICATE, () -> service.report(CommunityTargetType.POST, "post", new ReportRequest(CommunityReportReason.SPAM, null)));
        when(reports.existsByTargetTypeAndTargetIdAndReporterId(CommunityTargetType.POST, "post", "reporter")).thenReturn(false);
        when(reports.insert(any(CommunityReport.class))).thenThrow(new DuplicateKeyException("dup"));
        error(ErrorCode.COMMUNITY_REPORT_DUPLICATE, () -> service.report(CommunityTargetType.POST, "post", new ReportRequest(CommunityReportReason.SPAM, null)));
    }
    @Test void authorsCannotReportTheirOwnContent() {
        login("author", "STUDENT");
        error(ErrorCode.FORBIDDEN, () -> service.report(CommunityTargetType.POST, "post", new ReportRequest(CommunityReportReason.SPAM, null)));
        login("lan", "STUDENT");
        error(ErrorCode.FORBIDDEN, () -> service.report(CommunityTargetType.REPLY, "reply", new ReportRequest(CommunityReportReason.SPAM, null)));
        verify(reports, never()).insert(any(CommunityReport.class));
    }
    @Test void tenReportsAnHourIsTheLimit() {
        when(reports.countByReporterIdAndCreatedAtAfter(eq("reporter"), any(LocalDateTime.class))).thenReturn(9L);
        assertDoesNotThrow(() -> service.report(CommunityTargetType.POST, "post", new ReportRequest(CommunityReportReason.SPAM, null)));
        when(reports.countByReporterIdAndCreatedAtAfter(eq("reporter"), any(LocalDateTime.class))).thenReturn(10L);
        error(ErrorCode.TOO_MANY_REQUESTS, () -> service.report(CommunityTargetType.REPLY, "reply", new ReportRequest(CommunityReportReason.SPAM, null)));
        verify(reports, times(1)).insert(any(CommunityReport.class));
    }
    @Test void unavailableContentCannotBeReported() {
        post.setModerationStatus(CommunityModerationStatus.PENDING);
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.report(CommunityTargetType.POST, "post", new ReportRequest(CommunityReportReason.SPAM, null)));
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.report(CommunityTargetType.REPLY, "reply", new ReportRequest(CommunityReportReason.SPAM, null)));
        post.setModerationStatus(null); post.setHidden(true);
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.report(CommunityTargetType.POST, "post", new ReportRequest(CommunityReportReason.SPAM, null)));
        post.setHidden(null); reply.setHidden(true);
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.report(CommunityTargetType.REPLY, "reply", new ReportRequest(CommunityReportReason.SPAM, null)));
        reply.setHidden(null); reply.setDeleted(true);
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.report(CommunityTargetType.REPLY, "reply", new ReportRequest(CommunityReportReason.SPAM, null)));
        verify(reports, never()).insert(any(CommunityReport.class));
    }

    // ---- post review (1.5) ----
    CommunityPendingRevision revision(CommunityModerationStatus status) {
        var r = new CommunityPendingRevision(); r.setTitle("New title"); r.setBody("<p>New</p>");
        r.setBodyFormat(CommunityBodyFormat.HTML); r.setSourceRoadmapId("road"); r.setSubmittedAt(SUBMITTED); r.setStatus(status);
        return r;
    }
    Update lastUpdate() {
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), update.capture(), eq(CommunityPost.class));
        return update.getValue();
    }

    @Test void approvingANewPostIsConditionalOnTheVersionTheAdminSaw() {
        login("admin", "ADMIN");
        post.setModerationStatus(CommunityModerationStatus.PENDING); post.setSubmittedAt(SUBMITTED);
        service.approve("post", SUBMITTED);
        var query = ArgumentCaptor.forClass(Query.class);
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(query.capture(), update.capture(), eq(CommunityPost.class));
        assertEquals(SUBMITTED, query.getValue().getQueryObject().get("submittedAt"));
        var set = (Document) update.getValue().getUpdateObject().get("$set");
        assertEquals(CommunityModerationStatus.APPROVED, set.get("moderation_status"));
        assertEquals("admin", set.get("reviewed_by"));
        assertTrue(((Document) update.getValue().getUpdateObject().get("$unset")).containsKey("rejection_reason"));
        verify(audit).writeTarget(any(), eq("admin"), eq("COMMUNITY_POST"), eq("post"), eq("COMMUNITY_POST_APPROVE"), any(), any());
    }
    @Test void approvingARevisionCopiesItIntoThePostAndClearsIt() {
        login("admin", "ADMIN");
        post.setModerationStatus(CommunityModerationStatus.APPROVED);
        post.setPendingRevision(revision(CommunityModerationStatus.PENDING));
        service.approve("post", SUBMITTED);
        var update = lastUpdate();
        var set = (Document) update.getUpdateObject().get("$set");
        assertEquals("New title", set.get("title"));
        assertEquals("<p>New</p>", set.get("body"));
        assertEquals("road", set.get("source_roadmap_id"));
        assertFalse(set.containsKey("like_count") || set.containsKey("reply_count") || set.containsKey("accepted_reply_id"));
        assertTrue(((Document) update.getUpdateObject().get("$unset")).containsKey("pending_revision"));
    }
    @Test void aNewerSubmissionThanTheOneReviewedIsStale() {
        login("admin", "ADMIN");
        post.setModerationStatus(CommunityModerationStatus.PENDING); post.setSubmittedAt(SUBMITTED.plusMinutes(5));
        error(ErrorCode.COMMUNITY_SUBMISSION_STALE, () -> service.approve("post", SUBMITTED));
        error(ErrorCode.COMMUNITY_SUBMISSION_STALE, () -> service.reject("post", SUBMITTED, "No"));
        post.setSubmittedAt(SUBMITTED);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class))).thenReturn(modified(0));
        error(ErrorCode.COMMUNITY_SUBMISSION_STALE, () -> service.approve("post", SUBMITTED));
        verifyNoInteractions(audit);
    }
    @Test void nothingPendingMeansStaleAndMissingPostsAre404() {
        login("admin", "ADMIN");
        post.setModerationStatus(CommunityModerationStatus.APPROVED);
        error(ErrorCode.COMMUNITY_SUBMISSION_STALE, () -> service.approve("post", SUBMITTED));
        post.setModerationStatus(CommunityModerationStatus.REJECTED);
        error(ErrorCode.COMMUNITY_SUBMISSION_STALE, () -> service.approve("post", SUBMITTED));
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.approve("missing", SUBMITTED));
    }
    @Test void rejectingANewPostRecordsTheReason() {
        login("admin", "ADMIN");
        post.setModerationStatus(CommunityModerationStatus.PENDING); post.setSubmittedAt(SUBMITTED);
        service.reject("post", SUBMITTED, "  Missing the error message ");
        var set = (Document) lastUpdate().getUpdateObject().get("$set");
        assertEquals(CommunityModerationStatus.REJECTED, set.get("moderation_status"));
        assertEquals("Missing the error message", set.get("rejection_reason"));
        verify(audit).writeTarget(any(), eq("admin"), eq("COMMUNITY_POST"), eq("post"), eq("COMMUNITY_POST_REJECT"), any(), any());
    }
    @Test void rejectingARevisionKeepsTheApprovedVersion() {
        login("admin", "ADMIN");
        post.setModerationStatus(CommunityModerationStatus.APPROVED);
        post.setPendingRevision(revision(CommunityModerationStatus.PENDING));
        service.reject("post", SUBMITTED, "Off topic");
        var set = (Document) lastUpdate().getUpdateObject().get("$set");
        assertEquals(Set.of("pending_revision.status", "pending_revision.rejection_reason", "pending_revision.reviewed_by", "pending_revision.reviewed_at"), set.keySet());
        assertEquals(CommunityModerationStatus.REJECTED, set.get("pending_revision.status"));
    }
    @Test void rejectionNeedsAReasonOfAtMost500Characters() {
        login("admin", "ADMIN");
        post.setModerationStatus(CommunityModerationStatus.PENDING); post.setSubmittedAt(SUBMITTED);
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.reject("post", SUBMITTED, " "));
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.reject("post", SUBMITTED, null));
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.reject("post", SUBMITTED, "x".repeat(501)));
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class));
    }
    @Test void submissionQueueMergesNewPostsAndRevisionsOldestFirst() {
        post.setModerationStatus(CommunityModerationStatus.PENDING); post.setSubmittedAt(SUBMITTED.plusHours(2));
        post.setAuthorRole(CommunityAuthorRole.STUDENT);
        var revised = new CommunityPost(); revised.setId("revised"); revised.setModerationStatus(CommunityModerationStatus.APPROVED);
        revised.setTitle("Visible title"); revised.setBody("Visible"); revised.setAuthorId("t"); revised.setAuthorRole(CommunityAuthorRole.TEACHER);
        revised.setPendingRevision(revision(CommunityModerationStatus.PENDING));
        when(mongo.count(any(Query.class), eq(CommunityPost.class))).thenReturn(1L);
        when(mongo.find(any(Query.class), eq(CommunityPost.class))).thenReturn(List.of(post), List.of(revised));
        var topic = new CommunityTopic(); topic.setId("topic"); topic.setName("Topic");
        when(topics.findAllById(any())).thenReturn(List.of(topic));
        var page = service.submissions(1, 20);
        assertEquals(2, page.getTotalElements());
        assertEquals(List.of("revised", "post"), page.getData().stream().map(SubmissionView::postId).toList());
        var first = page.getData().getFirst();
        assertEquals(SubmissionKind.REVISION, first.kind());
        assertEquals("New title", first.title());
        assertEquals("Visible title", first.current().title());
        assertEquals(SubmissionKind.NEW, page.getData().get(1).kind());
        assertNull(page.getData().get(1).current());
        assertEquals("Topic", page.getData().get(1).topicName());
    }

    // ---- resolving reports (5.3) ----
    @Test void hidingAReplyHidesItClosesEveryOpenReportAndAudits() {
        login("admin", "ADMIN");
        when(reports.countByTargetTypeAndTargetIdAndStatus(CommunityTargetType.REPLY, "reply", CommunityReportStatus.OPEN)).thenReturn(3L);
        service.resolve(CommunityTargetType.REPLY, "reply", ResolveAction.HIDE, "spam links");
        var hide = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), hide.capture(), eq(CommunityReply.class));
        assertEquals(true, ((Document) hide.getValue().getUpdateObject().get("$set")).get("hidden"));
        var counter = ArgumentCaptor.forClass(Update.class);
        verify(mongo, times(2)).updateFirst(any(Query.class), counter.capture(), eq(CommunityPost.class));
        assertEquals(-1, ((Document) counter.getAllValues().get(0).getUpdateObject().get("$inc")).get("reply_count"));
        assertTrue(counter.getAllValues().get(1).getUpdateObject().containsKey("$unset"));
        var close = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateMulti(any(Query.class), close.capture(), eq(CommunityReport.class));
        var set = (Document) close.getValue().getUpdateObject().get("$set");
        assertEquals(CommunityReportStatus.RESOLVED_HIDDEN, set.get("status"));
        assertEquals("admin", set.get("resolved_by"));
        verify(audit).writeTarget(any(), eq("admin"), eq("COMMUNITY_REPLY"), eq("reply"), eq("COMMUNITY_HIDE"), any(), any());
    }
    @Test void keepingContentChangesNothingButTheReports() {
        login("admin", "ADMIN");
        when(reports.countByTargetTypeAndTargetIdAndStatus(CommunityTargetType.POST, "post", CommunityReportStatus.OPEN)).thenReturn(1L);
        service.resolve(CommunityTargetType.POST, "post", ResolveAction.KEEP, null);
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class));
        var close = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateMulti(any(Query.class), close.capture(), eq(CommunityReport.class));
        assertEquals(CommunityReportStatus.RESOLVED_KEPT, ((Document) close.getValue().getUpdateObject().get("$set")).get("status"));
        verify(audit).writeTarget(any(), eq("admin"), eq("COMMUNITY_POST"), eq("post"), eq("COMMUNITY_KEEP"), any(), any());
    }
    @Test void reportsOnContentTheAuthorDeletedAreClosedWithoutTouchingIt() {
        login("admin", "ADMIN");
        reply.setDeleted(true);
        when(reports.countByTargetTypeAndTargetIdAndStatus(CommunityTargetType.REPLY, "reply", CommunityReportStatus.OPEN)).thenReturn(2L);
        service.resolve(CommunityTargetType.REPLY, "reply", ResolveAction.HIDE, null);
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(CommunityReply.class));
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class));
        verify(mongo).updateMulti(any(Query.class), any(Update.class), eq(CommunityReport.class));
    }
    @Test void resolvingWithoutOpenReportsIs404() {
        login("admin", "ADMIN");
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.resolve(CommunityTargetType.POST, "post", ResolveAction.HIDE, null));
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.resolve(CommunityTargetType.POST, "post", null, null));
        verify(mongo, never()).updateMulti(any(Query.class), any(Update.class), any(Class.class));
    }
    @Test void restoringAReplyCountsItAgainUnlessTheAuthorDeletedIt() {
        login("admin", "ADMIN");
        reply.setHidden(true);
        service.restore(CommunityTargetType.REPLY, "reply");
        var counter = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(any(Query.class), counter.capture(), eq(CommunityPost.class));
        assertEquals(1, ((Document) counter.getValue().getUpdateObject().get("$inc")).get("reply_count"));
        verify(audit).writeTarget(any(), eq("admin"), eq("COMMUNITY_REPLY"), eq("reply"), eq("COMMUNITY_RESTORE"), any(), any());
        clearInvocations(mongo);
        when(mongo.updateFirst(any(Query.class), any(Update.class), any(Class.class))).thenReturn(modified(1));
        reply.setDeleted(true);
        service.restore(CommunityTargetType.REPLY, "reply");
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class));
    }
    @Test void restoringContentThatIsNotHiddenIs404() {
        login("admin", "ADMIN");
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(CommunityPost.class))).thenReturn(modified(0));
        error(ErrorCode.RESOURCE_NOT_FOUND, () -> service.restore(CommunityTargetType.POST, "post"));
        verifyNoInteractions(audit);
    }

    // ---- report queue (5.3) ----
    @Test void queueRowsBecomeGroupedViewsWithReasonsAndContent() {
        var row = new Document("_id", new Document("target_type", "REPLY").append("target_id", "reply"))
                .append("report_count", 2).append("last_reported_at", new Date()).append("post_id", "post")
                .append("items", List.of(new Document("reason", "SPAM"), new Document("reason", "OTHER").append("note", "link farm")));
        var rows = new AggregationResults<>(List.of(row), new Document());
        var total = new AggregationResults<>(List.of(new Document("total", 7)), new Document());
        when(mongo.aggregate(any(Aggregation.class), eq("CommunityReport"), eq(Document.class))).thenReturn(rows, total);
        reply.setAuthorName("Lan");
        var page = service.reportQueue("OPEN", 1, 20);
        assertEquals(7, page.getTotalElements());
        var group = page.getData().getFirst();
        assertEquals(CommunityTargetType.REPLY, group.targetType());
        assertEquals(2, group.reportCount());
        assertEquals(List.of(new ReportItem(CommunityReportReason.SPAM, null), new ReportItem(CommunityReportReason.OTHER, "link farm")), group.reports());
        assertEquals("Reply body", group.excerpt());
        assertEquals("Title", group.title());
        assertEquals("Lan", group.authorName());
        assertTrue(group.open());
        assertNotNull(group.lastReportedAt());
    }
    @Test void queueStatusMustBeOpenOrResolvedAndMissingContentShowsAsDeleted() {
        error(ErrorCode.METHOD_ARGUMENT_NOT_VALID, () -> service.reportQueue("ALL", 1, 20));
        var row = new Document("_id", new Document("target_type", "POST").append("target_id", "gone"))
                .append("report_count", 1).append("items", List.of(new Document("reason", "SPAM")));
        when(mongo.aggregate(any(Aggregation.class), eq("CommunityReport"), eq(Document.class)))
                .thenReturn(new AggregationResults<>(List.of(row), new Document()), new AggregationResults<>(List.of(), new Document()));
        when(posts.findById("gone")).thenReturn(Optional.empty());
        var group = service.reportQueue("RESOLVED", 1, 20).getData().getFirst();
        assertTrue(group.deleted());
        assertFalse(group.open());
        assertNull(group.excerpt());
    }
}
