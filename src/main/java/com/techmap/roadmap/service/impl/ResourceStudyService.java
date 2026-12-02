package com.techmap.roadmap.service.impl;

import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.Classroom;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.entity.ResourceStudyEvent;
import com.techmap.roadmap.entity.ResourceStudySession;
import com.techmap.roadmap.entity.ResourceStudyState;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.RoadmapPublishedVersion;
import com.techmap.roadmap.grpc.client.IStorageGrpcClient;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/** Learner-owned resource evidence. Published content and access are resolved on every call. */
@Service
public class ResourceStudyService {
    public static final String NODE_CONTENT = "__node_content__";
    private static final Duration SESSION_LIMIT = Duration.ofHours(12);
    private static final long MAX_ACTIVE_GAP_MILLIS = 15_000;
    private static final long ACTIVE_INTERACTION_WINDOW_MILLIS = 30_000;

    private final MongoTemplate mongo;
    private final RoadMapRepository roadmaps;
    private final ClassRoadmapAllocationService allocations;
    private final IStorageGrpcClient storage;
    private final Clock clock;

    @Autowired
    public ResourceStudyService(MongoTemplate mongo, RoadMapRepository roadmaps,
                                ClassRoadmapAllocationService allocations, IStorageGrpcClient storage) {
        this(mongo, roadmaps, allocations, storage, Clock.systemUTC());
    }

    ResourceStudyService(MongoTemplate mongo, RoadMapRepository roadmaps,
                         ClassRoadmapAllocationService allocations, IStorageGrpcClient storage, Clock clock) {
        this.mongo = mongo; this.roadmaps = roadmaps; this.allocations = allocations;
        this.storage = storage; this.clock = clock;
    }

    public record Evidence(String contentRevision, Instant openedAt, Instant completedAt, Instant reachedEndAt,
                           String lastReadPosition, String completionEvidenceType, long activeStudyMillis,
                           Instant lastActiveAt, boolean readerTracked, String sessionId,
                           long coveredMillis, long durationMillis, boolean trackingSupported,
                           long resumePositionMillis) {}
    public record Position(String eventId, int page, int totalPages, double offset,
                           boolean visible, boolean focused, boolean interacted) {}
    public record VideoPulse(String eventId, long sequence, long startMillis, long endMillis,
                             boolean playing, boolean visible, boolean focused, boolean seeking) {}
    public record ResourceActivityEvidence(String resourceId, String contentRevision, Instant openedAt,
            Instant completedAt, Instant reachedEndAt, String completionEvidenceType, long activeStudyMillis,
            Instant lastActiveAt) {}
    public record AllocationNodeActivity(String studentId, String nodeId, long activeStudyMillis,
            Instant lastActiveAt, List<ResourceActivityEvidence> resources) {}
    private record Context(String stateId, String revision, String kind, boolean readerTracked,
                           String userId, String allocationId, String roadmapId, String nodeId, String resourceId,
                           long durationMillis) {}

    public Evidence get(String roadmapId, String nodeId, String resourceId, String allocationId, String userId) {
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        return evidence(ctx, null);
    }

    /** Teacher read contract for C's allocation dashboard; only current class learners are returned. */
    public List<AllocationNodeActivity> allocationNodeActivity(String classId, String allocationId,
            String nodeId, String teacherId) {
        ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
        if (!Objects.equals(classId, allocation.getClassId()))
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        Classroom classroom = mongo.findById(classId, Classroom.class);
        if (classroom == null || !Objects.equals(teacherId, classroom.getOwnerId()))
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        List<String> learners = classroom.getStudents() == null ? List.of() : classroom.getStudents().stream()
                .map(Classroom.Student::userId).distinct().sorted().toList();
        if (learners.isEmpty()) return List.of();

        List<ResourceStudyState> states = mongo.find(Query.query(Criteria.where("allocationId").is(allocationId)
                .and("roadmapId").is(allocation.getRoadmapId()).and("nodeId").is(nodeId)
                .and("userId").in(learners)), ResourceStudyState.class);
        List<ResourceStudyEvent> events = states.isEmpty() ? List.of() : mongo.find(Query.query(
                Criteria.where("stateId").in(states.stream().map(ResourceStudyState::getId).toList())),
                ResourceStudyEvent.class);
        return learners.stream().map(learner -> {
            List<ResourceStudyState> learnerStates = states.stream()
                    .filter(state -> learner.equals(state.getUserId())).toList();
            var stateIds = learnerStates.stream().map(ResourceStudyState::getId).collect(java.util.stream.Collectors.toSet());
            List<ResourceStudyEvent> learnerEvents = events.stream().filter(event -> stateIds.contains(event.getStateId())).toList();
            long active = activeTimeMillis(learnerEvents);
            Instant lastActive = learnerEvents.stream().map(ResourceStudyEvent::getActiveEndAt)
                    .filter(Objects::nonNull).max(Instant::compareTo).orElse(null);
            List<ResourceActivityEvidence> resourceEvidence = learnerStates.stream()
                    .map(state -> {
                        List<ResourceStudyEvent> resourceEvents = learnerEvents.stream()
                                .filter(event -> state.getId().equals(event.getStateId())).toList();
                        return new ResourceActivityEvidence(state.getResourceId(), state.getContentRevision(),
                                state.getOpenedAt(), state.getCompletedAt(), state.getReachedEndAt(),
                                state.getCompletionEvidenceType(), activeTimeMillis(resourceEvents),
                                resourceEvents.stream().map(ResourceStudyEvent::getActiveEndAt)
                                        .filter(Objects::nonNull).max(Instant::compareTo).orElse(null));
                    }).sorted(java.util.Comparator.comparing(ResourceActivityEvidence::resourceId)
                            .thenComparing(ResourceActivityEvidence::contentRevision)).toList();
            return new AllocationNodeActivity(learner, nodeId, active, lastActive, resourceEvidence);
        }).toList();
    }

    public Evidence open(String roadmapId, String nodeId, String resourceId, String allocationId,
                         String eventId, String userId) {
        requireEventId(eventId);
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        ResourceStudySession existing = mongo.findOne(Query.query(Criteria.where("userId").is(userId)
                .and("openEventId").is(eventId)), ResourceStudySession.class);
        if (existing != null) {
            if (!ctx.stateId().equals(existing.getStateId())) invalidSession();
            return evidence(ctx, existing.getId());
        }
        Instant now = clock.instant();
        mongo.findAndModify(Query.query(Criteria.where("_id").is(ctx.stateId())),
                new Update().setOnInsert("userId", userId).setOnInsert("allocationId", ctx.allocationId())
                        .setOnInsert("roadmapId", roadmapId).setOnInsert("nodeId", nodeId)
                        .setOnInsert("resourceId", resourceId).setOnInsert("contentRevision", ctx.revision())
                        .setOnInsert("openedAt", now), FindAndModifyOptions.options().upsert(true).returnNew(true),
                ResourceStudyState.class);
        ResourceStudySession session = new ResourceStudySession();
        session.setId(UUID.randomUUID().toString());
        session.setStateId(ctx.stateId());
        session.setUserId(userId);
        session.setOpenEventId(eventId);
        session.setOpenedAt(now);
        try { mongo.insert(session); }
        catch (DuplicateKeyException duplicate) {
            session = mongo.findOne(Query.query(Criteria.where("userId").is(userId)
                    .and("openEventId").is(eventId)), ResourceStudySession.class);
            if (session == null || !ctx.stateId().equals(session.getStateId())) invalidSession();
        }
        return evidence(ctx, session.getId());
    }

    public Evidence position(String roadmapId, String nodeId, String resourceId, String allocationId,
                             String sessionId, Position position, String userId) {
        if (position == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        requireEventId(position.eventId());
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        if (!ctx.readerTracked()) throw new AppException(ErrorCode.RESOURCE_STUDY_KIND_INVALID);
        if (existingEvent(ctx, sessionId, position.eventId(), "POSITION")) return evidence(ctx, sessionId);
        ResourceStudySession session = session(ctx, sessionId);
        if (position.page() < 1 || position.totalPages() < 1 || position.page() > position.totalPages()
                || !Double.isFinite(position.offset()) || position.offset() < 0 || position.offset() > 1) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        if (session.getTotalPages() != null && session.getTotalPages() != position.totalPages()) invalidSession();
        String eventKey = eventKey(userId, position.eventId());
        Instant now = clock.instant();
        ResourceStudyEvent event = new ResourceStudyEvent();
        event.setId(eventKey); event.setSessionId(sessionId); event.setStateId(ctx.stateId());
        event.setUserId(userId); event.setKind("POSITION"); event.setReceivedAt(now);
        try { mongo.insert(event); }
        catch (DuplicateKeyException duplicate) { existingEvent(ctx, sessionId, position.eventId(), "POSITION"); return evidence(ctx, sessionId); }

        long credited = 0;
        if (position.visible() && position.focused()
                && session.getLastHeartbeatAt() != null && session.getLastInteractionAt() != null) {
            long gap = Duration.between(session.getLastHeartbeatAt(), now).toMillis();
            long sinceInteraction = Duration.between(session.getLastInteractionAt(), now).toMillis();
            if (gap > 0 && gap <= MAX_ACTIVE_GAP_MILLIS
                    && sinceInteraction >= 0 && sinceInteraction <= ACTIVE_INTERACTION_WINDOW_MILLIS) credited = gap;
        }
        String savedPosition = position.page() + ":" + position.totalPages() + ":" + position.offset();
        Query compare = Query.query(Criteria.where("_id").is(sessionId)
                .and("lastHeartbeatAt").is(session.getLastHeartbeatAt())
                .and("lastVideoSequence").is(session.getLastVideoSequence()).and("closedAt").is(null));
        Update sessionUpdate = new Update().set("lastHeartbeatAt", now).set("lastReadPosition", savedPosition)
                .set("totalPages", position.totalPages());
        if (position.interacted()) sessionUpdate.set("lastInteractionAt", now);
        if (credited > 0) sessionUpdate.inc("activeStudyMillis", credited);
        ResourceStudySession updated = mongo.findAndModify(compare, sessionUpdate,
                FindAndModifyOptions.options().returnNew(true), ResourceStudySession.class);
        if (updated != null) {
            if (credited > 0) mongo.updateFirst(Query.query(Criteria.where("_id").is(eventKey)),
                    new Update().set("creditedMillis", credited)
                            .set("activeStartAt", session.getLastHeartbeatAt()).set("activeEndAt", now),
                    ResourceStudyEvent.class);
            mongo.updateFirst(Query.query(Criteria.where("_id").is(ctx.stateId())
                            .orOperator(Criteria.where("lastPositionAt").lt(now), Criteria.where("lastPositionAt").is(null))),
                    new Update().set("lastReadPosition", savedPosition).set("lastPositionAt", now), ResourceStudyState.class);
        }
        return evidence(ctx, sessionId);
    }

    public Evidence videoPulse(String roadmapId, String nodeId, String resourceId, String allocationId,
                               String sessionId, VideoPulse pulse, String userId) {
        if (pulse == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        requireEventId(pulse.eventId());
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        if (!"VIDEO".equals(ctx.kind()) || ctx.durationMillis() <= 0)
            throw new AppException(ErrorCode.RESOURCE_STUDY_KIND_INVALID);
        if (existingEvent(ctx, sessionId, pulse.eventId(), "VIDEO_PULSE")) return evidence(ctx, sessionId);
        ResourceStudySession session = session(ctx, sessionId);
        if (pulse.sequence() < 1) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        if (session.getLastVideoSequence() != null && pulse.sequence() <= session.getLastVideoSequence())
            return evidence(ctx, sessionId);
        if (pulse.startMillis() < 0 || pulse.endMillis() < pulse.startMillis()
                || pulse.endMillis() > ctx.durationMillis())
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        Instant now = clock.instant();
        long gap = session.getLastHeartbeatAt() == null
                ? Duration.between(session.getOpenedAt(), now).toMillis()
                : Duration.between(session.getLastHeartbeatAt(), now).toMillis();
        long played = pulse.endMillis() - pulse.startMillis();
        boolean valid = pulse.playing() && pulse.visible() && pulse.focused() && !pulse.seeking()
                && gap >= 0 && gap <= MAX_ACTIVE_GAP_MILLIS
                && played > 0 && played <= Math.max(500, gap + 500)
                && (session.getLastVideoPositionMillis() == null
                    || Math.abs(pulse.startMillis() - session.getLastVideoPositionMillis()) <= 1000);
        String key = eventKey(userId, pulse.eventId());
        ResourceStudyEvent event = new ResourceStudyEvent();
        event.setId(key); event.setUserId(userId); event.setStateId(ctx.stateId());
        event.setSessionId(sessionId); event.setKind("VIDEO_PULSE"); event.setReceivedAt(now);
        try { mongo.insert(event); }
        catch (DuplicateKeyException duplicate) { existingEvent(ctx, sessionId, pulse.eventId(), "VIDEO_PULSE"); return evidence(ctx, sessionId); }
        Query compare = Query.query(Criteria.where("_id").is(sessionId)
                .and("lastHeartbeatAt").is(session.getLastHeartbeatAt())
                .and("lastVideoSequence").is(session.getLastVideoSequence()).and("closedAt").is(null));
        Update update = new Update().set("lastHeartbeatAt", now).set("lastVideoPositionMillis", pulse.endMillis())
                .set("lastVideoSequence", pulse.sequence());
        ResourceStudySession updated = mongo.findAndModify(compare, update,
                FindAndModifyOptions.options().returnNew(true), ResourceStudySession.class);
        if (updated != null && valid) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(key)),
                    new Update().set("videoStartMillis", pulse.startMillis())
                            .set("videoEndMillis", pulse.endMillis()).set("creditedMillis", gap)
                            .set("activeStartAt", session.getLastHeartbeatAt() == null ? session.getOpenedAt() : session.getLastHeartbeatAt())
                            .set("activeEndAt", now),
                    ResourceStudyEvent.class);
            long covered = coverage(ctx.stateId());
            if (meetsVideoThreshold(covered, ctx.durationMillis())) {
                mongo.updateFirst(Query.query(Criteria.where("_id").is(ctx.stateId()).and("completedAt").is(null)),
                        new Update().set("completedAt", now).set("completionEvidenceType", "VIDEO_COVERAGE"),
                        ResourceStudyState.class);
            }
        }
        return evidence(ctx, sessionId);
    }

    public Evidence reachedEnd(String roadmapId, String nodeId, String resourceId, String allocationId,
                               String sessionId, String eventId, String userId) {
        requireEventId(eventId);
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        if (!ctx.readerTracked()) throw new AppException(ErrorCode.RESOURCE_STUDY_KIND_INVALID);
        if (existingEvent(ctx, sessionId, eventId, "REACHED_END")) return evidence(ctx, sessionId);
        ResourceStudySession session = session(ctx, sessionId);
        String position = session.getLastReadPosition();
        if (position == null) throw new AppException(ErrorCode.RESOURCE_READER_END_REQUIRED);
        String[] parts = position.split(":");
        if (parts.length != 3 || Integer.parseInt(parts[0]) != Integer.parseInt(parts[1])
                || Double.parseDouble(parts[2]) < 0.98) throw new AppException(ErrorCode.RESOURCE_READER_END_REQUIRED);
        String key = eventKey(userId, eventId);
        ResourceStudyEvent event = new ResourceStudyEvent();
        event.setId(key); event.setUserId(userId); event.setStateId(ctx.stateId());
        event.setSessionId(sessionId); event.setKind("REACHED_END"); event.setReceivedAt(clock.instant());
        try { mongo.insert(event); }
        catch (DuplicateKeyException duplicate) { existingEvent(ctx, sessionId, eventId, "REACHED_END"); return evidence(ctx, sessionId); }
        mongo.updateFirst(Query.query(Criteria.where("_id").is(ctx.stateId()).and("reachedEndAt").is(null)),
                new Update().set("reachedEndAt", event.getReceivedAt()), ResourceStudyState.class);
        return evidence(ctx, sessionId);
    }

    public Evidence complete(String roadmapId, String nodeId, String resourceId, String allocationId,
                             String sessionId, String eventId, String userId) {
        requireEventId(eventId);
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        if ("VIDEO".equals(ctx.kind())) throw new AppException(ErrorCode.RESOURCE_STUDY_KIND_INVALID);
        if (existingEvent(ctx, sessionId, eventId, "COMPLETE")) return evidence(ctx, sessionId);
        session(ctx, sessionId);
        ResourceStudyState state = mongo.findById(ctx.stateId(), ResourceStudyState.class);
        if (ctx.readerTracked() && (state == null || state.getReachedEndAt() == null))
            throw new AppException(ErrorCode.RESOURCE_READER_END_REQUIRED);
        String key = eventKey(userId, eventId);
        ResourceStudyEvent event = new ResourceStudyEvent();
        event.setId(key); event.setUserId(userId); event.setStateId(ctx.stateId());
        event.setSessionId(sessionId); event.setKind("COMPLETE"); event.setReceivedAt(clock.instant());
        try { mongo.insert(event); }
        catch (DuplicateKeyException duplicate) { existingEvent(ctx, sessionId, eventId, "COMPLETE"); return evidence(ctx, sessionId); }
        mongo.updateFirst(Query.query(Criteria.where("_id").is(ctx.stateId()).and("completedAt").is(null)),
                new Update().set("completedAt", event.getReceivedAt())
                        .set("completionEvidenceType", ctx.readerTracked() ? "READER_VERIFIED" : "SELF_CONFIRMED"),
                ResourceStudyState.class);
        return evidence(ctx, sessionId);
    }

    public Evidence close(String roadmapId, String nodeId, String resourceId, String allocationId,
                          String sessionId, String userId) {
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        ResourceStudySession current = mongo.findById(sessionId, ResourceStudySession.class);
        if (current == null || !ctx.stateId().equals(current.getStateId()) || !userId.equals(current.getUserId()))
            invalidSession();
        if (current.getClosedAt() != null) return evidence(ctx, sessionId);
        session(ctx, sessionId);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(sessionId).and("closedAt").is(null)),
                new Update().set("closedAt", clock.instant()), ResourceStudySession.class);
        return evidence(ctx, sessionId);
    }

    private Evidence evidence(Context ctx, String sessionId) {
        ResourceStudyState state = mongo.findById(ctx.stateId(), ResourceStudyState.class);
        List<ResourceStudyEvent> events = mongo.find(Query.query(Criteria.where("stateId").is(ctx.stateId())),
                ResourceStudyEvent.class);
        long active = activeTimeMillis(events);
        Instant lastActive = events.stream().map(ResourceStudyEvent::getActiveEndAt)
                .filter(Objects::nonNull).max(Instant::compareTo).orElse(null);
        long resume = events.stream().filter(e -> e.getVideoEndMillis() != null)
                .max(java.util.Comparator.comparing(ResourceStudyEvent::getReceivedAt))
                .map(ResourceStudyEvent::getVideoEndMillis).orElse(0L);
        return new Evidence(ctx.revision(), state == null ? null : state.getOpenedAt(),
                state == null ? null : state.getCompletedAt(), state == null ? null : state.getReachedEndAt(),
                state == null ? null : state.getLastReadPosition(),
                state == null ? null : state.getCompletionEvidenceType(), active, lastActive,
                ctx.readerTracked(), sessionId, coverage(events), ctx.durationMillis(),
                "VIDEO".equals(ctx.kind()) && ctx.durationMillis() > 0, resume);
    }

    private long coverage(String stateId) {
        return coverage(mongo.find(Query.query(Criteria.where("stateId").is(stateId)), ResourceStudyEvent.class));
    }

    public static boolean meetsVideoThreshold(long covered, long duration) {
        return duration > 0 && covered * 3 >= duration * 2;
    }

    static long coverage(List<ResourceStudyEvent> events) {
        var ranges = events.stream().filter(e -> e.getVideoStartMillis() != null && e.getVideoEndMillis() != null)
                .sorted(java.util.Comparator.comparingLong(ResourceStudyEvent::getVideoStartMillis)).toList();
        long total = 0, end = 0;
        for (ResourceStudyEvent range : ranges) {
            long start = range.getVideoStartMillis(), nextEnd = range.getVideoEndMillis();
            if (nextEnd > end) { total += nextEnd - Math.max(start, end); end = nextEnd; }
        }
        return total;
    }

    static long activeTimeMillis(List<ResourceStudyEvent> events) {
        var spans = events.stream().filter(e -> e.getActiveStartAt() != null && e.getActiveEndAt() != null
                        && e.getActiveEndAt().isAfter(e.getActiveStartAt()))
                .sorted(java.util.Comparator.comparing(ResourceStudyEvent::getActiveStartAt)).toList();
        long total = 0;
        Instant end = null;
        for (ResourceStudyEvent span : spans) {
            Instant start = span.getActiveStartAt(), nextEnd = span.getActiveEndAt();
            if (end == null || start.isAfter(end)) total += Duration.between(start, nextEnd).toMillis();
            else if (nextEnd.isAfter(end)) total += Duration.between(end, nextEnd).toMillis();
            if (end == null || nextEnd.isAfter(end)) end = nextEnd;
        }
        return total;
    }

    private ResourceStudySession session(Context ctx, String sessionId) {
        ResourceStudySession session = mongo.findById(sessionId, ResourceStudySession.class);
        if (session == null || !ctx.stateId().equals(session.getStateId()) || !ctx.userId().equals(session.getUserId())
                || session.getClosedAt() != null || session.getOpenedAt().plus(SESSION_LIMIT).isBefore(clock.instant()))
            invalidSession();
        return session;
    }

    private boolean existingEvent(Context ctx, String sessionId, String eventId, String kind) {
        ResourceStudyEvent event = mongo.findById(eventKey(ctx.userId(), eventId), ResourceStudyEvent.class);
        if (event == null) return false;
        if (!ctx.stateId().equals(event.getStateId()) || !sessionId.equals(event.getSessionId())
                || !kind.equals(event.getKind()))
            invalidSession();
        return true;
    }

    private Context context(String roadmapId, String nodeId, String resourceId, String allocationId, String userId) {
        if (allocationId != null && !allocationId.isBlank()) {
            allocations.requireLearnerAllocationForRoadmap(allocationId, roadmapId, userId);
        } else {
            RoadMap roadmap = roadmaps.findById(roadmapId)
                    .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));
            boolean allowed = roadmap.getScope() == EAccessStatusRoadmap.PUBLIC
                    || Objects.equals(roadmap.getOwnerId(), userId)
                    || roadmap.getPermissions() != null && roadmap.getPermissions().stream()
                    .map(RoadMapAccessPermission::getUserId).anyMatch(userId::equals);
            if (!allowed) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        }
        RoadmapPublishedCurrent published = mongo.findById(roadmapId, RoadmapPublishedCurrent.class);
        List<Node> nodes = published == null ? null : published.getNodes();
        if (nodes == null) {
            RoadmapPublishedVersion legacy = mongo.findOne(Query.query(Criteria.where("roadmapId").is(roadmapId)
                            .and("versionNumber").exists(true))
                    .with(Sort.by(Sort.Direction.DESC, "versionNumber")), RoadmapPublishedVersion.class);
            nodes = legacy == null ? null : legacy.getNodes();
        }
        if (nodes == null) throw new AppException(ErrorCode.RESOURCE_NOT_FOUND);
        Node node = nodes.stream().filter(n -> nodeId.equals(n.getNodeId()))
                .findFirst().orElseThrow(() -> new AppException(ErrorCode.NODE_NOT_EXISTED));
        String kind;
        String contentIdentity;
        boolean tracked;
        long durationMillis = 0;
        if (NODE_CONTENT.equals(resourceId)) {
            if (node.getContent() == null || node.getContent().isBlank())
                throw new AppException(ErrorCode.RESOURCE_NOT_FOUND);
            kind = "CONTENT"; contentIdentity = node.getContent(); tracked = true;
        } else {
            ResourceNode resource = node.getResources() == null ? null : node.getResources().stream()
                    .filter(r -> resourceId.equals(r.getResourceId())).findFirst().orElse(null);
            if (resource == null) throw new AppException(ErrorCode.RESOURCE_NOT_FOUND);
            kind = resource.getKind();
            contentIdentity = resource.getFileId() != null ? resource.getFileId() : resource.getUrl();
            tracked = "PDF".equals(kind) && resource.getFileId() != null;
            if ("VIDEO".equals(kind) && resource.getFileId() != null) {
                IStorageGrpcClient.VideoMetadata metadata = storage.getVideoMetadata(resource.getFileId());
                if (metadata != null) durationMillis = metadata.durationMillis();
            }
        }
        String revision = digest(resourceId + "\n" + kind + "\n" + contentIdentity);
        String scope = allocationId == null || allocationId.isBlank() ? "SELF:" + roadmapId : "ALLOCATION:" + allocationId;
        String id = digest(userId + "\n" + scope + "\n" + roadmapId + "\n" + nodeId
                + "\n" + resourceId + "\n" + revision);
        return new Context(id, revision, kind, tracked, userId,
                allocationId == null || allocationId.isBlank() ? null : allocationId,
                roadmapId, nodeId, resourceId, durationMillis);
    }

    private static String digest(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static String eventKey(String userId, String eventId) { return digest(userId + ":" + eventId); }
    private static void requireEventId(String eventId) {
        try { UUID.fromString(eventId); }
        catch (Exception invalid) { throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
    }
    private static void invalidSession() { throw new AppException(ErrorCode.RESOURCE_STUDY_SESSION_INVALID); }
}
