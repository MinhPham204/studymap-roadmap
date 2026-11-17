package com.techmap.learning.community;

import static com.techmap.learning.community.CommunityDtos.*;
import com.techmap.roadmap.audit.AdminAuditOutboxWriter;
import com.techmap.roadmap.dto.response.PageResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.jsoup.Jsoup;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/** Reports from users, and the admin side of post review and report handling. */
@Service
@RequiredArgsConstructor
public class CommunityModerationService {
    static final int REPORTS_PER_HOUR = 10;
    private static final int EXCERPT_MAX = 200;
    private static final String COLLECTION = "CommunityReport";
    private final CommunityTopicRepository topics;
    private final CommunityPostRepository posts;
    private final CommunityReplyRepository replies;
    private final CommunityReportRepository reports;
    private final MongoTemplate mongo;
    private final AdminAuditOutboxWriter audit;
    /** Optional: absent in unit tests that build the service by hand. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CommunityNotifier notifier;
    void setNotifier(CommunityNotifier notifier) { this.notifier = notifier; }

    private AppException notFound() { return new AppException(ErrorCode.RESOURCE_NOT_FOUND); }
    private AppException invalid() { return new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
    private String actor() { return AuthenticationUtil.getUserIdFromToken(); }
    private String trimmed(String value, int max) {
        if (value == null || value.isBlank()) return null;
        if (value.trim().length() > max) throw invalid();
        return value.trim();
    }
    private int pageIndex(int page) { return Math.max(1, page) - 1; }
    private int pageSize(int size) { return Math.max(1, Math.min(50, size)); }
    private boolean hasHtml(CommunityBodyFormat format) { return format == CommunityBodyFormat.HTML; }
    private String excerpt(String body, CommunityBodyFormat format) {
        String raw = body == null ? "" : body;
        String plain = (hasHtml(format) ? Jsoup.parse(raw).text() : raw).replaceAll("\\s+", " ").trim();
        return plain.length() > EXCERPT_MAX ? plain.substring(0, EXCERPT_MAX) : plain;
    }

    // ---- reporting (any signed-in user) ----
    public void report(CommunityTargetType type, String targetId, ReportRequest request) {
        String user = AuthenticationUtil.getUserIdOrNull();
        if (user == null) throw new AppException(ErrorCode.UNAUTHENTICATED);
        if (request == null || request.reason() == null) throw invalid();
        String note = trimmed(request.note(), 500);
        if (request.reason() == CommunityReportReason.OTHER && note == null) throw invalid();
        String authorId, postId;
        if (type == CommunityTargetType.POST) {
            var post = posts.findByIdAndDeletedFalse(targetId).orElseThrow(this::notFound);
            if (!post.approved() || post.hiddenByModerator()) throw notFound();
            authorId = post.getAuthorId(); postId = post.getId();
        } else {
            var reply = replies.findByIdAndDeletedFalse(targetId).orElseThrow(this::notFound);
            var post = posts.findByIdAndDeletedFalse(reply.getPostId()).orElseThrow(this::notFound);
            if (reply.hiddenByModerator() || !post.approved() || post.hiddenByModerator()) throw notFound();
            authorId = reply.getAuthorId(); postId = reply.getPostId();
        }
        if (Objects.equals(authorId, user)) throw new AppException(ErrorCode.FORBIDDEN);
        if (reports.existsByTargetTypeAndTargetIdAndReporterId(type, targetId, user))
            throw new AppException(ErrorCode.COMMUNITY_REPORT_DUPLICATE);
        if (reports.countByReporterIdAndCreatedAtAfter(user, LocalDateTime.now().minusHours(1)) >= REPORTS_PER_HOUR)
            throw new AppException(ErrorCode.TOO_MANY_REQUESTS);
        var report = new CommunityReport();
        report.setTargetType(type); report.setTargetId(targetId); report.setPostId(postId); report.setReporterId(user);
        report.setReason(request.reason()); report.setNote(note); report.setStatus(CommunityReportStatus.OPEN);
        report.setCreatedAt(LocalDateTime.now());
        try { reports.insert(report); }
        catch (DuplicateKeyException duplicate) { throw new AppException(ErrorCode.COMMUNITY_REPORT_DUPLICATE); }
    }

    // ---- post review queue (admin) ----
    public PageResponse<SubmissionView> submissions(int page, int size) {
        int index = pageIndex(page), limit = pageSize(size), need = (index + 1) * limit;
        var fresh = Criteria.where("deleted").is(false).and("moderationStatus").is(CommunityModerationStatus.PENDING);
        var revised = Criteria.where("deleted").is(false).and("moderationStatus").in(CommunityModerationStatus.APPROVED, null)
                .and("pendingRevision.status").is(CommunityModerationStatus.PENDING);
        long total = mongo.count(Query.query(fresh), CommunityPost.class) + mongo.count(Query.query(revised), CommunityPost.class);
        var news = mongo.find(Query.query(fresh).with(Sort.by(Sort.Direction.ASC, "submittedAt", "id")).limit(need), CommunityPost.class);
        var revisions = mongo.find(Query.query(revised).with(Sort.by(Sort.Direction.ASC, "pendingRevision.submittedAt", "id")).limit(need), CommunityPost.class);
        var all = new ArrayList<CommunityPost>(news);
        all.addAll(revisions);
        var names = topicNames(all);
        var views = all.stream().map(p -> submission(p, names)).sorted(Comparator.comparing(SubmissionView::submittedAt,
                Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(SubmissionView::postId))
                .skip((long) index * limit).limit(limit).toList();
        return PageResponse.<SubmissionView>builder().currentPage(index + 1).pageSize(limit).totalElements(total)
                .totalPages((int) Math.ceil(total / (double) limit)).data(views).build();
    }
    private Map<String,String> topicNames(List<CommunityPost> values) {
        var names = new HashMap<String,String>();
        topics.findAllById(values.stream().map(CommunityPost::getTopicId).filter(Objects::nonNull).distinct().toList())
                .forEach(t -> names.put(t.getId(), t.getName()));
        return names;
    }
    private SubmissionView submission(CommunityPost p, Map<String,String> names) {
        var revision = p.approved() ? p.getPendingRevision() : null;
        if (revision != null && revision.getStatus() == CommunityModerationStatus.PENDING) {
            return new SubmissionView(p.getId(), SubmissionKind.REVISION, revision.getSubmittedAt(), p.getTopicId(),
                    names.get(p.getTopicId()), p.getAuthorId(), p.getAuthorName(), p.getAuthorRole(), p.getPostType(),
                    revision.getTitle(), revision.getBody(), revision.getBodyFormat() == null ? CommunityBodyFormat.PLAIN : revision.getBodyFormat(),
                    revision.getSourceRoadmapId(), new CurrentContent(p.getTitle(), p.getBody(),
                    p.getBodyFormat() == null ? CommunityBodyFormat.PLAIN : p.getBodyFormat(), p.getSourceRoadmapId(),
                    VideoView.of(p.getVideo())), null, VideoView.of(revision.getVideo()));
        }
        return new SubmissionView(p.getId(), SubmissionKind.NEW, p.getSubmittedAt(), p.getTopicId(), names.get(p.getTopicId()),
                p.getAuthorId(), p.getAuthorName(), p.getAuthorRole(), p.getPostType(), p.getTitle(), p.getBody(),
                p.getBodyFormat() == null ? CommunityBodyFormat.PLAIN : p.getBodyFormat(), p.getSourceRoadmapId(), null, null,
                VideoView.of(p.getVideo()));
    }

    /** Approves the new post or the pending revision the admin looked at; 409 when the author sent a newer one. */
    public void approve(String postId, LocalDateTime submittedAt) {
        var p = posts.findByIdAndDeletedFalse(postId).orElseThrow(this::notFound);
        String admin = actor();
        var now = LocalDateTime.now();
        var byId = Criteria.where("id").is(postId).and("deleted").is(false);
        var revision = p.approved() ? p.getPendingRevision() : null;
        if (p.getModerationStatus() == CommunityModerationStatus.PENDING) {
            if (!Objects.equals(p.getSubmittedAt(), submittedAt)) throw new AppException(ErrorCode.COMMUNITY_SUBMISSION_STALE);
            var result = mongo.updateFirst(Query.query(byId.and("moderationStatus").is(CommunityModerationStatus.PENDING)
                            .and("submittedAt").is(p.getSubmittedAt())),
                    new Update().set("moderation_status", CommunityModerationStatus.APPROVED).set("reviewed_by", admin)
                            .set("reviewed_at", now).unset("rejection_reason"), CommunityPost.class);
            if (result.getModifiedCount() == 0) throw new AppException(ErrorCode.COMMUNITY_SUBMISSION_STALE);
            audit("COMMUNITY_POST", postId, "COMMUNITY_POST_APPROVE", admin,
                    Map.of("status", "PENDING", "kind", "NEW"), Map.of("status", "APPROVED"));
            if (notifier != null) notifier.reviewed(p, p.getTitle(), true, false, p.getSubmittedAt());
        } else if (revision != null && revision.getStatus() == CommunityModerationStatus.PENDING) {
            if (!Objects.equals(revision.getSubmittedAt(), submittedAt)) throw new AppException(ErrorCode.COMMUNITY_SUBMISSION_STALE);
            boolean clipChanged = Boolean.TRUE.equals(revision.getVideoChanged());
            var approvedClip = clipChanged ? revision.getVideo() : p.getVideo();
            var apply = new Update().set("title", revision.getTitle()).set("body", revision.getBody())
                            .set("body_format", revision.getBodyFormat() == null ? CommunityBodyFormat.PLAIN : revision.getBodyFormat())
                            .set("source_roadmap_id", revision.getSourceRoadmapId()).set("updated_at", now)
                            .set("search_text", CommunitySearchText.of(revision.getTitle(), revision.getBody(), revision.getBodyFormat()))
                            .set("media_file_ids", revision.getMediaFileIds() != null ? revision.getMediaFileIds()
                                    : CommunityMedia.fileIds(revision.getBody(), revision.getBodyFormat(),
                                            approvedClip == null ? null : approvedClip.getFileId()))
                            .set("reviewed_by", admin).set("reviewed_at", now).unset("pending_revision");
            if (clipChanged) { if (revision.getVideo() == null) apply.unset("video"); else apply.set("video", revision.getVideo()); }
            var result = mongo.updateFirst(Query.query(byId.and("pendingRevision.submittedAt").is(revision.getSubmittedAt())
                            .and("pendingRevision.status").is(CommunityModerationStatus.PENDING)), apply, CommunityPost.class);
            if (result.getModifiedCount() == 0) throw new AppException(ErrorCode.COMMUNITY_SUBMISSION_STALE);
            audit("COMMUNITY_POST", postId, "COMMUNITY_POST_APPROVE", admin,
                    Map.of("status", "APPROVED", "kind", "REVISION"), Map.of("status", "APPROVED", "revision", "APPLIED"));
            if (notifier != null) notifier.reviewed(p, revision.getTitle(), true, true, revision.getSubmittedAt());
        } else {
            throw new AppException(ErrorCode.COMMUNITY_SUBMISSION_STALE);
        }
    }

    public void reject(String postId, LocalDateTime submittedAt, String reason) {
        String why = trimmed(reason, 500);
        if (why == null) throw invalid();
        var p = posts.findByIdAndDeletedFalse(postId).orElseThrow(this::notFound);
        String admin = actor();
        var now = LocalDateTime.now();
        var byId = Criteria.where("id").is(postId).and("deleted").is(false);
        var revision = p.approved() ? p.getPendingRevision() : null;
        if (p.getModerationStatus() == CommunityModerationStatus.PENDING) {
            if (!Objects.equals(p.getSubmittedAt(), submittedAt)) throw new AppException(ErrorCode.COMMUNITY_SUBMISSION_STALE);
            var result = mongo.updateFirst(Query.query(byId.and("moderationStatus").is(CommunityModerationStatus.PENDING)
                            .and("submittedAt").is(p.getSubmittedAt())),
                    new Update().set("moderation_status", CommunityModerationStatus.REJECTED).set("rejection_reason", why)
                            .set("reviewed_by", admin).set("reviewed_at", now), CommunityPost.class);
            if (result.getModifiedCount() == 0) throw new AppException(ErrorCode.COMMUNITY_SUBMISSION_STALE);
            audit("COMMUNITY_POST", postId, "COMMUNITY_POST_REJECT", admin,
                    Map.of("status", "PENDING", "kind", "NEW"), Map.of("status", "REJECTED", "reason", why));
            if (notifier != null) notifier.reviewed(p, p.getTitle(), false, false, p.getSubmittedAt());
        } else if (revision != null && revision.getStatus() == CommunityModerationStatus.PENDING) {
            if (!Objects.equals(revision.getSubmittedAt(), submittedAt)) throw new AppException(ErrorCode.COMMUNITY_SUBMISSION_STALE);
            var result = mongo.updateFirst(Query.query(byId.and("pendingRevision.submittedAt").is(revision.getSubmittedAt())
                            .and("pendingRevision.status").is(CommunityModerationStatus.PENDING)),
                    new Update().set("pending_revision.status", CommunityModerationStatus.REJECTED)
                            .set("pending_revision.rejection_reason", why).set("pending_revision.reviewed_by", admin)
                            .set("pending_revision.reviewed_at", now), CommunityPost.class);
            if (result.getModifiedCount() == 0) throw new AppException(ErrorCode.COMMUNITY_SUBMISSION_STALE);
            audit("COMMUNITY_POST", postId, "COMMUNITY_POST_REJECT", admin,
                    Map.of("status", "APPROVED", "kind", "REVISION"), Map.of("status", "APPROVED", "revision", "REJECTED", "reason", why));
            if (notifier != null) notifier.reviewed(p, revision.getTitle(), false, true, revision.getSubmittedAt());
        } else {
            throw new AppException(ErrorCode.COMMUNITY_SUBMISSION_STALE);
        }
    }

    // ---- search index (admin) ----
    private static final int REINDEX_BATCH = 200;

    /**
     * Computes {@code search_text} for posts that predate search. Only posts still missing the field are touched and
     * every write is conditional on it still being missing, so concurrent edits and repeated runs are safe.
     */
    public SearchReindexResult reindexSearch() {
        String admin = actor();
        long updated = 0;
        while (true) {
            var batch = mongo.find(Query.query(Criteria.where("searchText").exists(false).and("deleted").is(false))
                    .limit(REINDEX_BATCH), CommunityPost.class);
            if (batch.isEmpty()) break;
            long changed = 0;
            for (var post : batch) {
                var result = mongo.updateFirst(Query.query(Criteria.where("id").is(post.getId()).and("searchText").exists(false)),
                        new Update().set("search_text", CommunitySearchText.of(post.getTitle(), post.getBody(), post.getBodyFormat())),
                        CommunityPost.class);
                changed += result.getModifiedCount();
            }
            updated += changed;
            if (changed == 0) break;
        }
        audit("COMMUNITY_SEARCH", "community-post-index", "COMMUNITY_SEARCH_REINDEX", admin,
                Map.of(), Map.of("updated", updated));
        return new SearchReindexResult(updated);
    }

    // ---- report queue (admin) ----
    public PageResponse<ReportGroupView> reportQueue(String status, int page, int size) {
        boolean open = status == null || status.isBlank() || status.equals("OPEN");
        if (!open && !status.equals("RESOLVED")) throw invalid();
        int index = pageIndex(page), limit = pageSize(size);
        var match = Aggregation.match(open ? Criteria.where("status").is(CommunityReportStatus.OPEN.name())
                : Criteria.where("status").in(CommunityReportStatus.RESOLVED_HIDDEN.name(), CommunityReportStatus.RESOLVED_KEPT.name()));
        var group = Aggregation.group("target_type", "target_id").count().as("report_count")
                .max("created_at").as("last_reported_at").first("post_id").as("post_id")
                .push((org.springframework.data.mongodb.core.aggregation.AggregationExpression) context ->
                        new Document("reason", "$reason").append("note", "$note")).as("items");
        var pageAggregation = Aggregation.newAggregation(match, group,
                Aggregation.sort(Sort.Direction.DESC, "last_reported_at"),
                Aggregation.skip((long) index * limit), Aggregation.limit(limit));
        var countAggregation = Aggregation.newAggregation(match, group, Aggregation.count().as("total"));
        var rows = mongo.aggregate(pageAggregation, COLLECTION, Document.class).getMappedResults();
        var totals = mongo.aggregate(countAggregation, COLLECTION, Document.class).getMappedResults();
        long total = totals.isEmpty() || totals.getFirst().get("total") == null ? 0 : ((Number) totals.getFirst().get("total")).longValue();
        var views = rows.stream().map(row -> reportGroup(row, open)).toList();
        return PageResponse.<ReportGroupView>builder().currentPage(index + 1).pageSize(limit).totalElements(total)
                .totalPages((int) Math.ceil(total / (double) limit)).data(views).build();
    }
    @SuppressWarnings("unchecked")
    private ReportGroupView reportGroup(Document row, boolean open) {
        var id = (Document) row.get("_id");
        var type = CommunityTargetType.valueOf(String.valueOf(id.get("target_type")));
        String targetId = String.valueOf(id.get("target_id"));
        var items = new ArrayList<ReportItem>();
        for (Object entry : (List<Object>) row.getOrDefault("items", List.of())) {
            var item = (Document) entry;
            items.add(new ReportItem(CommunityReportReason.valueOf(String.valueOf(item.get("reason"))),
                    item.get("note") == null ? null : String.valueOf(item.get("note"))));
        }
        LocalDateTime last = row.get("last_reported_at") instanceof Date date
                ? LocalDateTime.ofInstant(date.toInstant(), java.time.ZoneId.systemDefault()) : null;
        String postId = row.get("post_id") == null ? null : String.valueOf(row.get("post_id"));
        long count = row.get("report_count") instanceof Number n ? n.longValue() : items.size();
        String excerpt = null, title = null, authorId = null, authorName = null;
        boolean hidden = false, deleted = true;
        if (type == CommunityTargetType.POST) {
            var post = posts.findById(targetId).orElse(null);
            if (post != null) {
                excerpt = excerpt(post.getBody(), post.getBodyFormat()); title = post.getTitle();
                authorId = post.getAuthorId(); authorName = post.getAuthorName();
                hidden = post.hiddenByModerator(); deleted = Boolean.TRUE.equals(post.getDeleted());
            }
        } else {
            var reply = replies.findById(targetId).orElse(null);
            if (reply != null) {
                excerpt = excerpt(reply.getBody(), reply.getBodyFormat());
                authorId = reply.getAuthorId(); authorName = reply.getAuthorName();
                hidden = reply.hiddenByModerator(); deleted = Boolean.TRUE.equals(reply.getDeleted());
                title = posts.findById(reply.getPostId()).map(CommunityPost::getTitle).orElse(null);
            }
        }
        return new ReportGroupView(type, targetId, postId, count, items, last, excerpt, title, authorId, authorName, hidden, deleted, open);
    }

    /** HIDE or KEEP the reported content and close every open report on it. */
    public void resolve(CommunityTargetType type, String targetId, ResolveAction action, String note) {
        if (action == null) throw invalid();
        String why = trimmed(note, 500);
        String admin = actor();
        if (reports.countByTargetTypeAndTargetIdAndStatus(type, targetId, CommunityReportStatus.OPEN) == 0) throw notFound();
        boolean hidden = false;
        if (action == ResolveAction.HIDE) hidden = hide(type, targetId, admin);
        var now = LocalDateTime.now();
        mongo.updateMulti(Query.query(Criteria.where("targetType").is(type).and("targetId").is(targetId)
                        .and("status").is(CommunityReportStatus.OPEN)),
                new Update().set("status", action == ResolveAction.HIDE ? CommunityReportStatus.RESOLVED_HIDDEN : CommunityReportStatus.RESOLVED_KEPT)
                        .set("resolved_by", admin).set("resolved_at", now).set("resolution_note", why == null ? "" : why),
                CommunityReport.class);
        audit("COMMUNITY_" + type.name(), targetId, action == ResolveAction.HIDE ? "COMMUNITY_HIDE" : "COMMUNITY_KEEP", admin,
                Map.of("action", "OPEN_REPORTS"), Map.of("hidden", hidden, "note", why == null ? "" : why));
    }
    /** Content the author already deleted keeps its deleted state and is not hidden again. */
    private boolean hide(CommunityTargetType type, String id, String admin) {
        var now = LocalDateTime.now();
        var hide = new Update().set("hidden", true).set("hidden_at", now).set("hidden_by", admin);
        if (type == CommunityTargetType.POST) {
            var post = posts.findById(id).orElseThrow(this::notFound);
            if (Boolean.TRUE.equals(post.getDeleted())) return false;
            mongo.updateFirst(Query.query(Criteria.where("id").is(id).and("hidden").ne(true)), hide, CommunityPost.class);
            return true;
        }
        var reply = replies.findById(id).orElseThrow(this::notFound);
        if (Boolean.TRUE.equals(reply.getDeleted())) return false;
        var result = mongo.updateFirst(Query.query(Criteria.where("id").is(id).and("deleted").is(false).and("hidden").ne(true)),
                hide, CommunityReply.class);
        if (result.getModifiedCount() > 0) {
            mongo.updateFirst(Query.query(Criteria.where("id").is(reply.getPostId()).and("deleted").is(false)),
                    new Update().inc("reply_count", -1), CommunityPost.class);
            mongo.updateFirst(Query.query(Criteria.where("id").is(reply.getPostId()).and("acceptedReplyId").is(id)),
                    new Update().unset("accepted_reply_id"), CommunityPost.class);
        }
        return true;
    }

    public void restore(CommunityTargetType type, String id) {
        String admin = actor();
        var unhide = new Update().unset("hidden").unset("hidden_at").unset("hidden_by");
        if (type == CommunityTargetType.POST) {
            var result = mongo.updateFirst(Query.query(Criteria.where("id").is(id).and("hidden").is(true)), unhide, CommunityPost.class);
            if (result.getModifiedCount() == 0) throw notFound();
        } else {
            var reply = replies.findById(id).orElseThrow(this::notFound);
            var result = mongo.updateFirst(Query.query(Criteria.where("id").is(id).and("hidden").is(true)), unhide, CommunityReply.class);
            if (result.getModifiedCount() == 0) throw notFound();
            if (!Boolean.TRUE.equals(reply.getDeleted())) {
                mongo.updateFirst(Query.query(Criteria.where("id").is(reply.getPostId()).and("deleted").is(false)),
                        new Update().inc("reply_count", 1), CommunityPost.class);
            }
        }
        audit("COMMUNITY_" + type.name(), id, "COMMUNITY_RESTORE", admin, Map.of("hidden", true), Map.of("hidden", false));
    }

    private void audit(String targetType, String targetId, String action, String admin,
                       Map<String,Object> before, Map<String,Object> after) {
        audit.writeTarget(UUID.randomUUID().toString(), admin, targetType, targetId, action, before, after);
    }
}
