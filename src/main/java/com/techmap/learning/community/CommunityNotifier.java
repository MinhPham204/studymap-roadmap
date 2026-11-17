package com.techmap.learning.community;

import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Publishes Community notification events on the shared Redis stream (design D1/D2 of
 * add-community-notifications). Called only after the main write succeeded; failures are logged and never
 * propagate, so a notification problem cannot fail a reply, review or accept.
 *
 * Payloads carry the actor name and a truncated post title only: never bodies or moderation reasons.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CommunityNotifier {
    static final String REPLY_ON_POST = "COMMUNITY_REPLY_ON_POST";
    static final String REPLY_TO_REPLY = "COMMUNITY_REPLY_TO_REPLY";
    static final String POST_APPROVED = "COMMUNITY_POST_APPROVED";
    static final String POST_REJECTED = "COMMUNITY_POST_REJECTED";
    static final String REPLY_ACCEPTED = "COMMUNITY_REPLY_ACCEPTED";
    static final String REFERENCE_TYPE = "COMMUNITY_POST";
    private static final String ORIGIN = "roadmap-service";

    private final NotificationStreamPublisher publisher;

    /** A reply was created. {@code quoted} is the reply it quotes, or null. */
    public void replyCreated(CommunityPost post, CommunityReply reply, CommunityReply quoted) {
        try {
            String actor = reply.getAuthorId();
            boolean quotedIsPostAuthor = quoted != null && Objects.equals(quoted.getAuthorId(), post.getAuthorId());
            if (!Objects.equals(post.getAuthorId(), actor) && !quotedIsPostAuthor) {
                send(REPLY_ON_POST, post.getAuthorId(), post.getId(), post.getTitle(), reply.getAuthorName(),
                        "community-reply:" + reply.getId() + ":post", null);
            }
            if (quoted != null && !Objects.equals(quoted.getAuthorId(), actor)) {
                send(REPLY_TO_REPLY, quoted.getAuthorId(), post.getId(), post.getTitle(), reply.getAuthorName(),
                        "community-reply:" + reply.getId() + ":quote", null);
            }
        } catch (RuntimeException ex) {
            log.warn("Community reply notification skipped: {}", ex.toString());
        }
    }

    /** An admin approved or rejected a new post ({@code revision=false}) or a pending edit. */
    public void reviewed(CommunityPost post, String title, boolean approved, boolean revision, Object submittedAt) {
        try {
            send(approved ? POST_APPROVED : POST_REJECTED, post.getAuthorId(), post.getId(), title, null,
                    "community-review:" + post.getId() + ":" + submittedAt, revision ? "REVISION" : "NEW");
        } catch (RuntimeException ex) {
            log.warn("Community review notification skipped: {}", ex.toString());
        }
    }

    /** The question author accepted {@code reply} as the answer. */
    public void accepted(CommunityPost post, CommunityReply reply) {
        try {
            if (Objects.equals(reply.getAuthorId(), post.getAuthorId())) return;
            send(REPLY_ACCEPTED, reply.getAuthorId(), post.getId(), post.getTitle(), post.getAuthorName(),
                    "community-accept:" + post.getId() + ":" + reply.getId(), null);
        } catch (RuntimeException ex) {
            log.warn("Community accept notification skipped: {}", ex.toString());
        }
    }

    private void send(String key, String receiver, String postId, String title, String actorName, String eventId,
            String kind) {
        if (receiver == null || receiver.isBlank()) return;
        Map<String, String> metadata = new LinkedHashMap<>();
        metadata.put("eventId", eventId);
        if (actorName != null) metadata.put("actorName", actorName);
        if (title != null) metadata.put("postTitle", title.length() > 80 ? title.substring(0, 80) : title);
        if (kind != null) metadata.put("kind", kind);
        publisher.publish(NotificationEventMessage.builder().templateKey(key).originService(ORIGIN)
                .receiverUserId(receiver).referenceType(REFERENCE_TYPE).referenceId(postId).metadata(metadata).build());
    }
}
