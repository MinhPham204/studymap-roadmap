package com.techmap.learning.community;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Who may open a storage file that Community content references (design D1/D2 of
 * add-community-reply-images-and-post-clips). Answers the storage service's gRPC question with the same rules the
 * read APIs use: approved, not hidden and not deleted content is visible to everyone, including guests; its author
 * additionally sees it while it is pending, rejected, hidden or only present in a pending revision.
 */
@Component
@RequiredArgsConstructor
public class CommunityFileAccess {
    private static final Pattern FILE_ID = Pattern.compile("^[0-9a-fA-F]{24}$");
    private static final int LIMIT = 50;
    private final MongoTemplate mongo;

    /** True when {@code userId} (blank for guests) may open {@code fileId}; database failures propagate. */
    public boolean canAccess(String fileId, String userId) { return canAccess(fileId, userId, false); }

    /**
     * {@code moderator} (an ADMIN verified by storage) additionally opens media of any post or reply that is not
     * deleted, so pending posts, pending revisions and hidden content can be reviewed.
     */
    public boolean canAccess(String fileId, String userId, boolean moderator) {
        if (fileId == null || !FILE_ID.matcher(fileId).matches()) return false;
        String id = fileId.toLowerCase();
        String user = userId == null || userId.isBlank() ? null : userId;
        return postGrantsAccess(id, user, moderator) || replyGrantsAccess(id, user, moderator);
    }

    private Criteria references(String id, String... fields) {
        // Older documents have no media_file_ids; fall back to the stored image path in their body.
        var legacy = Pattern.compile(Pattern.quote("/storage/file/" + id + "/access"), Pattern.CASE_INSENSITIVE);
        var any = new java.util.ArrayList<Criteria>();
        for (String field : fields) any.add(Criteria.where(field).is(id));
        any.add(Criteria.where("mediaFileIds").exists(false).and("body").regex(legacy));
        return new Criteria().orOperator(any.toArray(Criteria[]::new));
    }

    private boolean inCurrent(List<String> mediaIds, String body, String id) {
        if (mediaIds != null) return mediaIds.contains(id);
        return body != null && body.toLowerCase().contains("/storage/file/" + id + "/access");
    }

    private boolean postGrantsAccess(String id, String user, boolean moderator) {
        var query = Query.query(new Criteria().andOperator(Criteria.where("deleted").is(false),
                references(id, "mediaFileIds", "pendingRevision.mediaFileIds"))).limit(LIMIT);
        for (var post : mongo.find(query, CommunityPost.class)) {
            boolean current = inCurrent(post.getMediaFileIds(), post.getBody(), id);
            boolean revision = post.getPendingRevision() != null && post.getPendingRevision().getMediaFileIds() != null
                    && post.getPendingRevision().getMediaFileIds().contains(id);
            boolean everyone = current && post.approved() && !post.hiddenByModerator();
            boolean author = user != null && Objects.equals(user, post.getAuthorId()) && (current || revision);
            if (everyone || author || moderator && (current || revision)) return true;
        }
        return false;
    }

    private boolean replyGrantsAccess(String id, String user, boolean moderator) {
        var query = Query.query(new Criteria().andOperator(Criteria.where("deleted").is(false),
                references(id, "mediaFileIds"))).limit(LIMIT);
        for (var reply : mongo.find(query, CommunityReply.class)) {
            if (!inCurrent(reply.getMediaFileIds(), reply.getBody(), id)) continue;
            var post = mongo.findById(reply.getPostId(), CommunityPost.class);
            if (post == null || Boolean.TRUE.equals(post.getDeleted())) continue;
            boolean everyone = post.approved() && !post.hiddenByModerator() && !reply.hiddenByModerator();
            boolean author = user != null && Objects.equals(user, reply.getAuthorId());
            if (everyone || author || moderator) return true;
        }
        return false;
    }
}
