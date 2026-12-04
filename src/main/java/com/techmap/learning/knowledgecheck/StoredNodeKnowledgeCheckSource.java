package com.techmap.learning.knowledgecheck;

import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.*;
import static com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.*;

import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.service.NodeContentSourceResolver;
import java.util.List;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/** Server-owned Draft revision and insert-only Published snapshot sources. */
@Component
public final class StoredNodeKnowledgeCheckSource implements SourcePort {
    private final RoadMapRepository roadmaps;
    private final org.springframework.data.mongodb.core.MongoTemplate mongo;
    private final KnowledgeCheckSourceTransactions transactions;

    private final NodeContentSourceResolver sources;
    @org.springframework.beans.factory.annotation.Autowired
    public StoredNodeKnowledgeCheckSource(RoadMapRepository roadmaps,
            org.springframework.data.mongodb.core.MongoTemplate mongo, KnowledgeCheckSourceTransactions transactions,
            NodeContentSourceResolver sources) {
        this.roadmaps = roadmaps;
        this.mongo = mongo;
        this.transactions = transactions;
        this.sources = sources;
    }
    public SourceRef current(Actor actor, String roadmapId, String nodeId, String versionId) {
        if (versionId == null || versionId.isBlank()) return current(actor, roadmapId, nodeId);
        var version = version(actor, roadmapId, versionId);
        return publishedSnapshot(version, nodeId).ref();
    }
    public java.util.List<RoadmapPublishedSource.Summary> versions(Actor actor, String roadmapId) {
        owned(actor, roadmapId);
        if (mongo == null) return java.util.List.of();
        var query = org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("roadmapId").is(roadmapId)
                        .and("ownerId").exists(true))
                .with(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "publishedAt"));
        return mongo.find(query, RoadmapPublishedSource.class).stream().map(RoadmapPublishedSource::summary).toList();
    }
    public RoadmapPublishedSource.Summary publish(Actor actor, SourceRef expected) {
        if (expected == null || expected.kind() != SourceKind.DRAFT || expected.versionId() != null)
            throw new DraftException(Reason.INVALID_REQUEST);
        loadForEditing(actor, expected);
        return transactions.write(actor.userId(), expected, () -> {
            var roadmap = owned(actor, expected.roadmapId());
            var draft = mongo.findById(expected.roadmapId(), RoadmapDraft.class);
            if (draft == null || !matchesDraftRevision(draft, expected))
                throw new DraftException(Reason.SOURCE_CHANGED);
            var version = new RoadmapPublishedSource(java.util.UUID.randomUUID().toString(), expected.roadmapId(),
                    actor.userId(), draft.getName(), draft.getDescription(), List.copyOf(draft.getNodes()),
                    List.copyOf(Objects.requireNonNullElse(draft.getEdges(), List.of())), List.copyOf(roadmap.getResources()),
                    draft.getCheckpointSequence(), java.time.Instant.now());
            mongo.insert(version); // only insertion is exposed; Draft changes never update this document
            return version.summary();
        });
    }
    private RoadmapPublishedSource version(Actor actor, String roadmapId, String versionId) {
        if (mongo == null) throw new DraftException(Reason.SOURCE_UNAVAILABLE);
        owned(actor, roadmapId);
        var query = org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("_id").is(versionId).and("roadmapId").is(roadmapId)
                        .and("ownerId").exists(true));
        var version = mongo.findOne(query, RoadmapPublishedSource.class);
        if (version == null) throw new DraftException(Reason.NOT_FOUND);
        return version;
    }
    private SourceSnapshot publishedSnapshot(RoadmapPublishedSource version, String nodeId) {
        var node = version.nodes().stream().filter(n -> java.util.Objects.equals(nodeId, n.getNodeId())).findFirst()
                .orElseThrow(() -> new DraftException(Reason.NOT_FOUND));
        return new SourceSnapshot(new SourceRef(version.roadmapId(), nodeId, SourceKind.PUBLISHED,
                "published:" + version.id(), version.id()), plainText(java.util.Objects.requireNonNullElse(node.getContent(), "")), version.ownerId());
    }
    private RoadMap owned(Actor actor, String roadmapId) {
        if (actor == null || !actor.teacher() || actor.userId() == null || actor.userId().isBlank()) throw new DraftException(Reason.FORBIDDEN);
        var roadmap = roadmaps.findByIdAndIsDeletedFalse(roadmapId)
                .orElseThrow(() -> new DraftException(Reason.NOT_FOUND));
        if (!Objects.equals(roadmap.getOwnerId(), actor.userId())) throw new DraftException(Reason.FORBIDDEN);
        return roadmap;
    }

    public SourceRef current(Actor actor, String roadmapId, String nodeId) {
        return snapshot(actor, roadmapId, nodeId).ref();
    }

    @Override
    public SourceSnapshot loadForEditing(Actor actor, SourceRef requested) {
        if (requested == null) throw new DraftException(Reason.INVALID_REQUEST);
        var actual = requested.kind() == SourceKind.PUBLISHED
                ? publishedSnapshot(version(actor, requested.roadmapId(), requested.versionId()), requested.nodeId())
                : snapshot(actor, requested.roadmapId(), requested.nodeId());
        if (requested.kind() == null || (requested.kind() == SourceKind.DRAFT && requested.versionId() != null))
            throw new DraftException(Reason.INVALID_REQUEST);
        if (!actual.ref().equals(requested)) throw new DraftException(Reason.SOURCE_CHANGED);
        return actual;
    }

    private SourceSnapshot snapshot(Actor actor, String roadmapId, String nodeId) {
        if (actor == null || !actor.teacher() || actor.userId() == null || actor.userId().isBlank()) throw new DraftException(Reason.FORBIDDEN);
        if (roadmapId == null || roadmapId.isBlank() || nodeId == null || nodeId.isBlank()) {
            throw new DraftException(Reason.INVALID_REQUEST);
        }
        RoadMap roadmap = owned(actor, roadmapId);
        var draft = sources.draft(roadmap);
        var node = findNode(draft, nodeId);
        if (node == null) throw new DraftException(Reason.NOT_FOUND);
        String raw = Objects.requireNonNullElse(node.getContent(), "");
        return new SourceSnapshot(new SourceRef(roadmapId, nodeId, SourceKind.DRAFT, draftRevision(raw), null),
                plainText(raw), roadmap.getOwnerId());
    }
    static Node findNode(RoadmapDraft draft, String nodeId) {
        return Objects.requireNonNullElse(draft.getNodes(), List.<Node>of()).stream()
                .filter(node -> node != null && nodeId.equals(node.getNodeId())).findFirst().orElse(null);
    }

    private static boolean matchesDraftRevision(RoadmapDraft draft, SourceRef ref) {
        var node = findNode(draft, ref.nodeId());
        return node != null && draftRevision(node.getContent()).equals(ref.revision());
    }

    static String draftRevision(String content) {
        return "draft-content:" + fingerprint(Objects.requireNonNullElse(content, ""));
    }

    static String plainText(String raw) {
        return HtmlUtils.htmlUnescape(raw
                .replaceAll("(?is)<(script|style|iframe)\\b[^>]*>.*?</\\1\\s*>", " ")
                .replaceAll("(?s)<[^>]*>", " ")).replace('\u00a0', ' ').strip();
    }

    static String fingerprint(String content) {
        try {
            return "b1-content-sha256:" + HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
