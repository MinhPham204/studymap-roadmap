package com.techmap.classes;

import com.techmap.learning.entity.*;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.*;
import static com.techmap.classes.AllocationDtos.*;

@Service
@RequiredArgsConstructor
public class PublishedVersionService {
    private final MongoTemplate mongo;

    public List<Source> sources(String userId) {
        return mongo.find(Query.query(Criteria.where("ownerId").is(userId).and("is_deleted").ne(true)), RoadMap.class)
                .stream().map(r -> new Source(r.getId(), r.getName(), sourceContents(r))).toList();
    }

    public VersionSummary publish(String roadmapId, PublishRequest request, String userId) {
        var source = source(roadmapId, userId, true);
        if (request == null || !request.approveContent()) invalid();
        var v = new PublishedVersion();
        v.setId(UUID.randomUUID().toString()); v.setRoadmapId(roadmapId); v.setOwnerId(userId);
        v.setName(source.getName()); v.setDescription(source.getDescription()); v.setPublishedAt(Instant.now());
        v.setNodes(source.getNodes()); v.setEdges(source.getEdges());
        v.setQuizzes(select(request.quizIds(), Quiz.class, roadmapId, userId));
        v.setFlashcards(select(request.flashcardIds(), FlashcardSet.class, roadmapId, userId));
        v.setAssignments(select(request.assignmentIds(), Assignment.class, roadmapId, userId));
        var nodeIds = source.getNodes().stream().filter(n -> n.getNodeType() != com.techmap.roadmap.enums.ENodeType.NO_TOPIC_NODE)
                .map(com.techmap.roadmap.entity.Node::getNodeId).toList();
        for (var q : v.getQuizzes()) {
            if (hasInvalidNode(q.getNodeId(), nodeIds) || q.getQuestions() == null
                    || q.getQuestions().stream().noneMatch(question -> !Boolean.TRUE.equals(question.getDeleted()))) invalid();
        }
        for (var f : v.getFlashcards()) {
            if (hasInvalidNode(f.getNodeId(), nodeIds) || f.getCards() == null || f.getCards().isEmpty()) invalid();
        }
        // Mongo's converter omits transient back-references and makes a detached deep copy.
        var bson = new Document(); mongo.getConverter().write(v, bson);
        return summary(mongo.insert(mongo.getConverter().read(PublishedVersion.class, bson)));
    }

    public List<VersionSummary> list(String roadmapId, String userId) {
        source(roadmapId, userId, false);
        return mongo.find(Query.query(Criteria.where("roadmapId").is(roadmapId))
                .with(Sort.by(Sort.Direction.DESC, "publishedAt", "_id")), PublishedVersion.class)
                .stream().map(this::summary).toList();
    }

    public PublishedVersion forAllocation(String roadmapId, String versionId, String userId) {
        source(roadmapId, userId, false);
        var v = require(versionId);
        if (!Objects.equals(v.getRoadmapId(), roadmapId)) invalid();
        return v;
    }

    public PublishedVersion require(String versionId) {
        var v = versionId == null ? null : mongo.findById(versionId, PublishedVersion.class);
        if (v == null) throw new AppException(ErrorCode.PUBLISHED_VERSION_NOT_FOUND);
        return v;
    }

    public List<Content> contents(PublishedVersion v) {
        var result = new ArrayList<Content>();
        v.getQuizzes().forEach(q -> result.add(new Content("QUIZ", q.getId(), q.getNodeId(), q.getTitle())));
        v.getFlashcards().forEach(f -> result.add(new Content("FLASHCARD", f.getId(), f.getNodeId(), f.getTitle())));
        v.getAssignments().forEach(a -> result.add(new Content("ASSIGNMENT", a.getId(), null, a.getTitle())));
        return result;
    }

    public static String key(Content c) { return c.kind() + ":" + c.contentId(); }

    private VersionSummary summary(PublishedVersion v) {
        return new VersionSummary(v.getId(), v.getRoadmapId(), v.getName(), v.getPublishedAt(), contents(v));
    }

    private RoadMap source(String id, String userId, boolean ownerOnly) {
        var r = id == null ? null : mongo.findById(id, RoadMap.class);
        if (r == null || Boolean.TRUE.equals(r.getIsDeleted())) throw new AppException(ErrorCode.ROADMAP_NOT_EXISTED);
        boolean owner = Objects.equals(r.getOwnerId(), userId);
        boolean reader = r.getScope() == EAccessStatusRoadmap.PUBLIC || (r.getPermissions() != null
                && r.getPermissions().stream().anyMatch(p -> Objects.equals(p.getUserId(), userId)));
        if (!owner && (ownerOnly || !reader)) throw new AppException(ErrorCode.FORBIDDEN);
        return r;
    }

    private List<Content> sourceContents(RoadMap r) {
        var v = new PublishedVersion();
        v.setQuizzes(mongo.find(Query.query(Criteria.where("roadmap_id").is(r.getId()).and("deleted").ne(true)
                .and("teacher_id").is(r.getOwnerId())), Quiz.class));
        v.setFlashcards(mongo.find(Query.query(Criteria.where("roadmap_id").is(r.getId()).and("deleted").ne(true)
                .and("teacher_id").is(r.getOwnerId())), FlashcardSet.class));
        v.setAssignments(mongo.find(Query.query(Criteria.where("roadmap_id").is(r.getId()).and("is_deleted").ne(true)
                .and("teacher_id").is(r.getOwnerId())), Assignment.class));
        return contents(v);
    }

    private <T> List<T> select(List<String> ids, Class<T> type, String roadmapId, String ownerId) {
        if (ids == null || ids.size() > 500 || new HashSet<>(ids).size() != ids.size()
                || ids.stream().anyMatch(id -> id == null || id.isBlank())) invalid();
        var result = new ArrayList<T>();
        for (var id : ids) {
            T value = mongo.findById(id, type);
            if (value == null) invalid();
            var bson = new Document(); mongo.getConverter().write(value, bson);
            if (!Objects.equals(bson.getString("roadmap_id"), roadmapId)
                    || !Objects.equals(bson.getString("teacher_id"), ownerId)
                    || Boolean.TRUE.equals(bson.get("deleted")) || Boolean.TRUE.equals(bson.get("is_deleted"))) invalid();
            result.add(value);
        }
        return result;
    }

    // Existing learning screens also create roadmap-level content without a node.
    // Keep that scope in the snapshot; the class owner assigns a node in the study plan.
    private boolean hasInvalidNode(String nodeId, List<String> nodeIds) {
        return nodeId != null && !nodeId.isBlank() && !nodeIds.contains(nodeId);
    }

    private void invalid() { throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
}
