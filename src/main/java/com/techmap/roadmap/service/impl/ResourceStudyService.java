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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Learner-owned resource evidence. Published content and access are resolved on every call. */
@Service
public class ResourceStudyService {
    private static final Logger log = LoggerFactory.getLogger(ResourceStudyService.class);
    public static final String NODE_CONTENT = "__node_content__";
    private static final Duration SESSION_LIMIT = Duration.ofHours(12);
    private static final long MAX_ACTIVE_GAP_MILLIS = 15_000;
    private static final long ACTIVE_INTERACTION_WINDOW_MILLIS = 30_000;
    private static final long CONTENT_HEARTBEAT_MILLIS = 10_000;
    private static final int CONTENT_CAS_RETRIES = 8;

    private final MongoTemplate mongo;
    private final RoadMapRepository roadmaps;
    private final ClassRoadmapAllocationService allocations;
    private final IStorageGrpcClient storage;
    private final Clock clock;
    @Value("${studymap.node-content-reading.diagnostics:false}")
    private boolean nodeContentDiagnostics;
    @Value("${spring.profiles.active:}")
    private String activeProfiles = "";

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
                           long resumePositionMillis, Integer pdfPageCount, Integer validPdfPages,
                           java.util.Map<String, ResourceStudyState.PdfPageProgress> pdfPages,
                           long maxWatchedMillis, List<NodeContentManifest.Block> contentManifest,
                           Map<String, Long> contentBlockMillis, long contentCompletedWeightMillis,
                           long contentTotalWeightMillis, ContentLocation contentLocation) {
        public Evidence(String contentRevision, Instant openedAt, Instant completedAt, Instant reachedEndAt,
                        String lastReadPosition, String completionEvidenceType, long activeStudyMillis,
                        Instant lastActiveAt, boolean readerTracked, String sessionId, long coveredMillis,
                        long durationMillis, boolean trackingSupported, long resumePositionMillis,
                        Integer pdfPageCount, Integer validPdfPages,
                        Map<String, ResourceStudyState.PdfPageProgress> pdfPages, long maxWatchedMillis) {
            this(contentRevision, openedAt, completedAt, reachedEndAt, lastReadPosition, completionEvidenceType,
                    activeStudyMillis, lastActiveAt, readerTracked, sessionId, coveredMillis, durationMillis,
                    trackingSupported, resumePositionMillis, pdfPageCount, validPdfPages, pdfPages, maxWatchedMillis,
                    List.of(), Map.of(), 0, 0, null);
        }
        public Evidence(String contentRevision, Instant openedAt, Instant completedAt, Instant reachedEndAt,
                        String lastReadPosition, String completionEvidenceType, long activeStudyMillis,
                        Instant lastActiveAt, boolean readerTracked, String sessionId, long coveredMillis,
                        long durationMillis, boolean trackingSupported, long resumePositionMillis) {
            this(contentRevision, openedAt, completedAt, reachedEndAt, lastReadPosition, completionEvidenceType,
                    activeStudyMillis, lastActiveAt, readerTracked, sessionId, coveredMillis, durationMillis,
                    trackingSupported, resumePositionMillis, null, 0, java.util.Map.of(), coveredMillis);
        }
    }
    public record Position(String eventId, int page, int totalPages, double offset,
                           boolean visible, boolean focused, boolean interacted,
                           Integer pageCount, java.util.List<PdfPageSnapshot> pages, Long sequence,
                           String contentRevision, List<ContentBlockSnapshot> contentBlocks,
                           ContentLocation contentLocation) {
        public Position(String eventId, int page, int totalPages, double offset,
                        boolean visible, boolean focused, boolean interacted) {
            this(eventId, page, totalPages, offset, visible, focused, interacted, null, null, null, null, null, null);
        }
        public Position(String eventId, int page, int totalPages, double offset,
                        boolean visible, boolean focused, boolean interacted, Integer pageCount,
                        List<PdfPageSnapshot> pages) {
            this(eventId, page, totalPages, offset, visible, focused, interacted, pageCount, pages,
                    null, null, null, null);
        }
    }
    public record ContentBlockSnapshot(int blockIndex, long sessionQualifiedMillis) {}
    public record ContentStartEvidence(String contentRevision, int blockIndex, boolean visible, boolean focused) {}
    public record ContentLocation(Integer blockIndex, Double blockOffset, Double scrollOffset) {}
    public record PdfPageSnapshot(int page, int viewedZones, int qualifiedMillis) {}
    public record VideoPulse(String eventId, long sequence, long startMillis, long endMillis,
                             boolean playing, boolean visible, boolean focused, boolean seeking) {}
    public record ResourceActivityEvidence(String resourceId, String contentRevision, Instant openedAt,
            Instant completedAt, Instant reachedEndAt, String completionEvidenceType, long activeStudyMillis,
            Instant lastActiveAt) {}
    public record AllocationNodeActivity(String studentId, String nodeId, long activeStudyMillis,
            Instant lastActiveAt, List<ResourceActivityEvidence> resources) {}
    private record Context(String stateId, String revision, String kind, boolean readerTracked,
                           String userId, String allocationId, String roadmapId, String nodeId, String resourceId,
                           long durationMillis, String contentHtml) {}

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
        return open(roadmapId, nodeId, resourceId, allocationId, eventId, null, userId);
    }

    public Evidence open(String roadmapId, String nodeId, String resourceId, String allocationId,
                         String eventId, ContentStartEvidence startEvidence, String userId) {
        requireEventId(eventId);
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        NodeContentManifest.Manifest contentManifest = NODE_CONTENT.equals(resourceId) ? manifest(ctx) : null;
        if (contentManifest != null) {
            boolean startValid = validStart(startEvidence, ctx, contentManifest);
            if (diagnosticsEnabled()) {
                boolean revisionMatches = startEvidence != null && ctx.revision().equals(startEvidence.contentRevision());
                boolean blockExists = startEvidence != null && contentManifest.blocks().stream()
                        .anyMatch(block -> block.blockIndex() == startEvidence.blockIndex());
                log.info("Node content session eligibility result={} startEvidencePresent={} revisionMatches={} visible={} focused={} blockExists={} backendBlockCount={}",
                        startValid ? "ELIGIBLE" : "BLOCKED", startEvidence != null, revisionMatches,
                        startEvidence != null && startEvidence.visible(), startEvidence != null && startEvidence.focused(),
                        blockExists, contentManifest.blocks().size());
            }
            if (!startValid)
                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
            ResourceStudyState existingState = mongo.findById(ctx.stateId(), ResourceStudyState.class);
            if (existingState != null && existingState.getCompletedAt() != null) {
                if (diagnosticsEnabled()) log.info("Node content session creation result=NOT_CREATED reason=ALREADY_COMPLETED");
                return evidence(ctx, null);
            }
            pruneExpiredContentCheckpoints(ctx);
        }
        ResourceStudySession existing = mongo.findOne(Query.query(Criteria.where("userId").is(userId)
                .and("openEventId").is(eventId)), ResourceStudySession.class);
        if (existing != null) {
            if (!ctx.stateId().equals(existing.getStateId())) invalidSession();
            if (NODE_CONTENT.equals(resourceId) && existing.getClosedAt() == null)
                initializeContentSessionCheckpoint(ctx, existing.getId(), existing.getOpenedAt());
            return evidence(ctx, existing.getId());
        }
        Instant now = clock.instant();
        Update stateUpdate = new Update().setOnInsert("userId", userId).setOnInsert("allocationId", ctx.allocationId())
                        .setOnInsert("roadmapId", roadmapId).setOnInsert("nodeId", nodeId)
                        .setOnInsert("resourceId", resourceId).setOnInsert("contentRevision", ctx.revision())
                        .setOnInsert("openedAt", now);
        if (contentManifest != null) {
            stateUpdate.setOnInsert("contentBlockMillis", Map.of())
                    .setOnInsert("contentSessionCheckpoints", Map.of())
                    .setOnInsert("contentProgressRevision", 0L)
                    .set("contentBlockCount", contentManifest.blocks().size())
                    .set("contentTotalWeightMillis", contentManifest.totalWeightMillis());
        }
        mongo.findAndModify(Query.query(Criteria.where("_id").is(ctx.stateId())), stateUpdate,
                FindAndModifyOptions.options().upsert(true).returnNew(true), ResourceStudyState.class);
        if (contentManifest != null) initializeContentFields(ctx.stateId());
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
        if (contentManifest != null) initializeContentSessionCheckpoint(ctx, session.getId(), session.getOpenedAt());
        if (contentManifest != null && diagnosticsEnabled())
            log.info("Node content session creation result=CREATED");
        return evidence(ctx, session.getId());
    }

    public Evidence position(String roadmapId, String nodeId, String resourceId, String allocationId,
                             String sessionId, Position position, String userId) {
        if (position == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        if (!ctx.readerTracked()) throw new AppException(ErrorCode.RESOURCE_STUDY_KIND_INVALID);
        if (NODE_CONTENT.equals(resourceId)) return contentPosition(ctx, sessionId, position);
        if ("PDF".equals(ctx.kind())) return pdfPosition(ctx, sessionId, position);
        requireEventId(position.eventId());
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

    private Evidence pdfPosition(Context ctx, String sessionId, Position request) {
        ResourceStudySession session = session(ctx, sessionId);
        if (request.pageCount() == null || request.pageCount() < 1 || request.pageCount() > 2000
                || request.pages() == null || request.pages().size() > request.pageCount())
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        ResourceStudyState state = mongo.findById(ctx.stateId(), ResourceStudyState.class);
        if (state != null && state.getCompletedAt() != null) return evidence(ctx, sessionId);
        if (state != null && state.getPdfPageCount() != null && !state.getPdfPageCount().equals(request.pageCount())) invalidSession();
        for (PdfPageSnapshot p : request.pages()) {
            if (p == null || p.page() < 1 || p.page() > request.pageCount() || p.viewedZones() < 0
                    || p.viewedZones() > 1023 || p.qualifiedMillis() < 0 || p.qualifiedMillis() > 5000)
                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        if (state == null || state.getPdfPageCount() == null) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(ctx.stateId()).and("pdfPageCount").is(null)),
                    new Update().set("pdfPageCount", request.pageCount()), ResourceStudyState.class);
            state = mongo.findById(ctx.stateId(), ResourceStudyState.class);
            if (state == null || !Integer.valueOf(request.pageCount()).equals(state.getPdfPageCount())) invalidSession();
        }
        for (PdfPageSnapshot p : request.pages()) {
            String page = "pdfPages." + p.page();
            Update update = new Update().bitwise(page + ".viewedZones").or(p.viewedZones())
                    .max(page + ".qualifiedMillis", p.qualifiedMillis());
            mongo.updateFirst(Query.query(Criteria.where("_id").is(ctx.stateId())
                    .and("pdfPageCount").is(request.pageCount())), update, ResourceStudyState.class);
        }
        state = mongo.findById(ctx.stateId(), ResourceStudyState.class);
        int valid = validPdfPages(state);
        int required = requiredPdfPages(request.pageCount());
        if (valid >= required) mongo.updateFirst(Query.query(Criteria.where("_id").is(ctx.stateId()).and("completedAt").is(null)),
                new Update().set("completedAt", clock.instant()).set("completionEvidenceType", "PDF_PAGE_COVERAGE"), ResourceStudyState.class);
        return evidence(ctx, sessionId);
    }

    private int validPdfPages(ResourceStudyState state) {
        if (state == null || state.getPdfPages() == null) return 0;
        return (int) state.getPdfPages().values().stream().filter(p -> isValidPdfPage(p.viewedZones(), p.qualifiedMillis())).count();
    }

    static int requiredPdfPages(int pageCount) { return (int) Math.ceil(pageCount * 0.9); }
    static boolean isValidPdfPage(int mask, int millis) { return Integer.bitCount(mask) >= 9 && millis >= 5000; }

    private Evidence contentPosition(Context ctx, String sessionId, Position request) {
        if (request.sequence() == null || request.sequence() < 1 || request.contentRevision() == null
                || !ctx.revision().equals(request.contentRevision()) || request.contentBlocks() == null)
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        requireEventId(request.eventId());
        ResourceStudySession session = session(ctx, sessionId);
        initializeContentFields(ctx.stateId());
        NodeContentManifest.Manifest manifest = manifest(ctx);
        if (manifest.blocks().isEmpty()) throw new AppException(ErrorCode.RESOURCE_STUDY_KIND_INVALID);
        ResourceStudyState initial = mongo.findById(ctx.stateId(), ResourceStudyState.class);
        if (initial == null) invalidSession();
        if (initial.getCompletedAt() != null) {
            ResourceStudyState.ContentSessionCheckpoint accepted = initial.getContentSessionCheckpoints() == null
                    ? null : initial.getContentSessionCheckpoints().get(sessionId);
            if (accepted != null && accepted.sequence() == request.sequence()
                    && request.eventId().equals(accepted.eventId()))
                ensureContentActivityEvent(ctx, sessionId, request.eventId(), accepted);
            return evidence(ctx, sessionId);
        }

        Map<Integer, NodeContentManifest.Block> byIndex = new HashMap<>();
        manifest.blocks().forEach(block -> byIndex.put(block.blockIndex(), block));
        Map<Integer, Long> submitted = new HashMap<>();
        for (ContentBlockSnapshot block : request.contentBlocks()) {
            if (block == null || !byIndex.containsKey(block.blockIndex()) || block.sessionQualifiedMillis() < 0
                    || submitted.putIfAbsent(block.blockIndex(), block.sessionQualifiedMillis()) != null)
                throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        if (request.contentLocation() != null) validateLocation(request.contentLocation(), byIndex);

        Instant now = clock.instant();
        long elapsed = Math.max(0, Duration.between(session.getOpenedAt(), now).toMillis());
        for (int attempt = 0; attempt < CONTENT_CAS_RETRIES; attempt++) {
            ResourceStudyState state = mongo.findById(ctx.stateId(), ResourceStudyState.class);
            if (state == null) invalidSession();
            if (state.getCompletedAt() != null) return evidence(ctx, sessionId);
            Map<String, ResourceStudyState.ContentSessionCheckpoint> checkpoints = state.getContentSessionCheckpoints() == null
                    ? new HashMap<>() : new HashMap<>(state.getContentSessionCheckpoints());
            ResourceStudyState.ContentSessionCheckpoint previous = checkpoints.get(sessionId);
            if (previous == null) previous = new ResourceStudyState.ContentSessionCheckpoint(0, null,
                    session.getOpenedAt(), null, null, 0, Map.of(), false);
            if (previous.closed()) invalidSession();
            if (request.sequence() <= previous.sequence()) {
                if (request.sequence() == previous.sequence() && request.eventId().equals(previous.eventId()))
                    ensureContentActivityEvent(ctx, sessionId, request.eventId(), previous);
                return evidence(ctx, sessionId);
            }

            Map<String, Long> sessionMillis = previous.blockMillis() == null
                    ? new HashMap<>() : new HashMap<>(previous.blockMillis());
            Map<String, Long> aggregate = state.getContentBlockMillis() == null
                    ? new HashMap<>() : new HashMap<>(state.getContentBlockMillis());
            for (Map.Entry<Integer, Long> entry : submitted.entrySet()) {
                String key = Integer.toString(entry.getKey());
                long prior = sessionMillis.getOrDefault(key, 0L);
                long raw = entry.getValue();
                if (raw < prior || raw > elapsed) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
                long accepted = Math.min(raw, byIndex.get(entry.getKey()).requiredMillis());
                long delta = accepted - Math.min(prior, byIndex.get(entry.getKey()).requiredMillis());
                sessionMillis.put(key, accepted);
                if (delta > 0) aggregate.put(key, Math.min(byIndex.get(entry.getKey()).requiredMillis(),
                        aggregate.getOrDefault(key, 0L) + delta));
            }

            long completedWeight = manifest.blocks().stream().filter(block ->
                    aggregate.getOrDefault(Integer.toString(block.blockIndex()), 0L) >= block.requiredMillis())
                    .mapToLong(NodeContentManifest.Block::requiredMillis).sum();
            long totalWeight = manifest.totalWeightMillis();
            long interval = Math.min(CONTENT_HEARTBEAT_MILLIS,
                    Math.max(0, Duration.between(previous.acceptedAt(), now).toMillis()));
            long activeMillis = request.visible() && request.focused() ? interval : 0;
            Instant activeStart = activeMillis == 0 ? null : now.minusMillis(activeMillis);
            checkpoints.put(sessionId, new ResourceStudyState.ContentSessionCheckpoint(request.sequence(),
                    request.eventId(), now, activeStart, activeMillis == 0 ? null : now, activeMillis, sessionMillis, false));

            long revision = state.getContentProgressRevision();
            Query compare = Query.query(Criteria.where("_id").is(ctx.stateId())
                    .and("contentProgressRevision").is(revision));
            Update update = new Update().set("contentBlockMillis", aggregate)
                    .set("contentSessionCheckpoints", checkpoints)
                    .set("contentTotalWeightMillis", totalWeight)
                    .set("contentBlockCount", manifest.blocks().size())
                    .set("contentProgressRevision", revision + 1);
            if (request.contentLocation() != null && (state.getLastPositionAt() == null
                    || !now.isBefore(state.getLastPositionAt()))) {
                update.set("contentBlockIndex", request.contentLocation().blockIndex())
                        .set("contentBlockOffset", request.contentLocation().blockOffset())
                        .set("contentScrollOffset", request.contentLocation().scrollOffset())
                        .set("lastPositionAt", now);
            }
            boolean meetsThreshold = totalWeight > 0 && java.math.BigInteger.valueOf(completedWeight)
                    .multiply(java.math.BigInteger.valueOf(100))
                    .compareTo(java.math.BigInteger.valueOf(totalWeight).multiply(java.math.BigInteger.valueOf(90))) >= 0;
            if (meetsThreshold && state.getCompletedAt() == null)
                update.set("completedAt", now).set("completionEvidenceType", "CONTENT_COVERAGE");

            ResourceStudyState updated = mongo.findAndModify(compare, update,
                    FindAndModifyOptions.options().returnNew(true), ResourceStudyState.class);
            if (updated != null) {
                ensureContentActivityEvent(ctx, sessionId, request.eventId(), checkpoints.get(sessionId));
                return evidence(ctx, sessionId);
            }
        }
        throw new IllegalStateException("Content progress changed repeatedly while applying an activity snapshot");
    }

    private void ensureContentActivityEvent(Context ctx, String sessionId, String eventId,
            ResourceStudyState.ContentSessionCheckpoint checkpoint) {
        if (existingEvent(ctx, sessionId, eventId, "CONTENT_ACTIVITY")) return;
        ResourceStudyEvent event = new ResourceStudyEvent();
        event.setId(eventKey(ctx.userId(), eventId)); event.setSessionId(sessionId); event.setStateId(ctx.stateId());
        event.setUserId(ctx.userId()); event.setKind("CONTENT_ACTIVITY"); event.setReceivedAt(checkpoint.acceptedAt());
        event.setCreditedMillis(checkpoint.activeMillis()); event.setActiveStartAt(checkpoint.activeStartAt());
        event.setActiveEndAt(checkpoint.activeEndAt());
        try { mongo.insert(event); }
        catch (DuplicateKeyException duplicate) { existingEvent(ctx, sessionId, eventId, "CONTENT_ACTIVITY"); }
    }

    private void initializeContentFields(String stateId) {
        Query missingRevision = Query.query(Criteria.where("_id").is(stateId).and("contentProgressRevision").is(null));
        mongo.updateFirst(missingRevision, new Update().set("contentProgressRevision", 0L), ResourceStudyState.class);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(stateId).and("contentBlockMillis").is(null)),
                new Update().set("contentBlockMillis", Map.of()), ResourceStudyState.class);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(stateId).and("contentSessionCheckpoints").is(null)),
                new Update().set("contentSessionCheckpoints", Map.of()), ResourceStudyState.class);
    }

    private void initializeContentSessionCheckpoint(Context ctx, String sessionId, Instant openedAt) {
        for (int attempt = 0; attempt < CONTENT_CAS_RETRIES; attempt++) {
            ResourceStudyState state = mongo.findById(ctx.stateId(), ResourceStudyState.class);
            if (state == null) invalidSession();
            Map<String, ResourceStudyState.ContentSessionCheckpoint> checkpoints = state.getContentSessionCheckpoints() == null
                    ? new HashMap<>() : new HashMap<>(state.getContentSessionCheckpoints());
            ResourceStudyState.ContentSessionCheckpoint current = checkpoints.get(sessionId);
            if (current != null) {
                if (current.closed()) invalidSession();
                return;
            }
            checkpoints.put(sessionId, new ResourceStudyState.ContentSessionCheckpoint(0, null, openedAt,
                    null, null, 0, Map.of(), false));
            ResourceStudyState updated = mongo.findAndModify(Query.query(Criteria.where("_id").is(ctx.stateId())
                            .and("contentProgressRevision").is(state.getContentProgressRevision())),
                    new Update().set("contentSessionCheckpoints", checkpoints)
                            .inc("contentProgressRevision", 1),
                    FindAndModifyOptions.options().returnNew(true), ResourceStudyState.class);
            if (updated != null) return;
        }
        throw new IllegalStateException("Content session checkpoint could not be initialized after repeated updates");
    }

    private void closeContentSessionCheckpoint(Context ctx, String sessionId) {
        Instant closedAt = clock.instant();
        for (int attempt = 0; attempt < CONTENT_CAS_RETRIES; attempt++) {
            ResourceStudyState state = mongo.findById(ctx.stateId(), ResourceStudyState.class);
            if (state == null) return;
            Map<String, ResourceStudyState.ContentSessionCheckpoint> checkpoints = state.getContentSessionCheckpoints() == null
                    ? new HashMap<>() : new HashMap<>(state.getContentSessionCheckpoints());
            ResourceStudyState.ContentSessionCheckpoint current = checkpoints.get(sessionId);
            if (current != null && current.closed()) return;
            checkpoints.put(sessionId, new ResourceStudyState.ContentSessionCheckpoint(
                    current == null ? 0 : current.sequence(), current == null ? null : current.eventId(),
                    closedAt, current == null ? null : current.activeStartAt(),
                    current == null ? null : current.activeEndAt(), current == null ? 0 : current.activeMillis(),
                    current == null || current.blockMillis() == null ? Map.of() : current.blockMillis(), true));
            ResourceStudyState updated = mongo.findAndModify(Query.query(Criteria.where("_id").is(ctx.stateId())
                            .and("contentProgressRevision").is(state.getContentProgressRevision())),
                    new Update().set("contentSessionCheckpoints", checkpoints)
                            .inc("contentProgressRevision", 1),
                    FindAndModifyOptions.options().returnNew(true), ResourceStudyState.class);
            if (updated != null) return;
        }
        throw new IllegalStateException("Content session could not be closed after repeated concurrent updates");
    }

    private void pruneExpiredContentCheckpoints(Context ctx) {
        ResourceStudyState state = mongo.findById(ctx.stateId(), ResourceStudyState.class);
        if (state == null || state.getContentSessionCheckpoints() == null || state.getContentSessionCheckpoints().isEmpty()) return;
        Instant cutoff = clock.instant().minus(SESSION_LIMIT);
        Map<String, ResourceStudyState.ContentSessionCheckpoint> active = new HashMap<>();
        state.getContentSessionCheckpoints().forEach((id, checkpoint) -> {
            if (checkpoint.acceptedAt() != null && !checkpoint.acceptedAt().isBefore(cutoff)) active.put(id, checkpoint);
        });
        if (active.size() != state.getContentSessionCheckpoints().size()) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(ctx.stateId())
                            .and("contentProgressRevision").is(state.getContentProgressRevision())),
                    new Update().set("contentSessionCheckpoints", active)
                            .inc("contentProgressRevision", 1), ResourceStudyState.class);
        }
    }

    private NodeContentManifest.Manifest manifest(Context ctx) {
        NodeContentManifest.Manifest manifest = NodeContentManifest.build(ctx.contentHtml());
        if (diagnosticsEnabled()) {
            Map<String, Long> typeCounts = new TreeMap<>();
            manifest.blocks().forEach(block -> typeCounts.merge(block.type(), 1L, Long::sum));
            String scope = ctx.allocationId() == null ? "SELF:" + ctx.roadmapId()
                    : "ALLOCATION:" + ctx.allocationId();
            log.info("Node content manifest generated roadmapId={} nodeId={} learningScope={} contentSource=PUBLISHED contentRevision={} semanticElementCount={} segmentCount={} typeCounts={} totalWeightMillis={}",
                    ctx.roadmapId(), ctx.nodeId(), scope, ctx.revision(), manifest.semanticBlockCount(),
                    manifest.blocks().size(), typeCounts, manifest.totalWeightMillis());
        }
        return manifest;
    }

    private boolean diagnosticsEnabled() {
        if (!nodeContentDiagnostics) return false;
        String profiles = Objects.requireNonNullElse(activeProfiles, "").trim();
        if (profiles.isEmpty()) return true; // Local development commonly runs with Spring's default profile.
        String[] active = java.util.Arrays.stream(profiles.split(","))
                .map(String::trim).map(String::toLowerCase)
                .toArray(String[]::new);
        if (java.util.Arrays.stream(active).anyMatch(profile -> profile.equals("prod") || profile.equals("production")))
            return false;
        return java.util.Arrays.stream(active).anyMatch(profile -> profile.equals("dev") || profile.equals("development")
                || profile.equals("local") || profile.equals("test"));
    }

    private boolean validStart(ContentStartEvidence start, Context ctx, NodeContentManifest.Manifest manifest) {
        return start != null && ctx.revision().equals(start.contentRevision()) && start.visible() && start.focused()
                && manifest.blocks().stream().anyMatch(block -> block.blockIndex() == start.blockIndex());
    }

    private static void validateLocation(ContentLocation location, Map<Integer, NodeContentManifest.Block> byIndex) {
        if (location.blockIndex() != null && !byIndex.containsKey(location.blockIndex()))
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        if (!validRatio(location.blockOffset()) || !validRatio(location.scrollOffset()))
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    }

    private static boolean validRatio(Double value) {
        return value == null || Double.isFinite(value) && value >= 0 && value <= 1;
    }

    public Evidence videoPulse(String roadmapId, String nodeId, String resourceId, String allocationId,
                               String sessionId, VideoPulse pulse, String userId) {
        if (pulse == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        requireEventId(pulse.eventId());
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        if (!"VIDEO".equals(ctx.kind()) || ctx.durationMillis() <= 0)
            throw new AppException(ErrorCode.RESOURCE_STUDY_KIND_INVALID);
        boolean duplicate = existingEvent(ctx, sessionId, pulse.eventId(), "VIDEO_PULSE");
        ResourceStudySession session = session(ctx, sessionId);
        ResourceStudyState currentState = mongo.findById(ctx.stateId(), ResourceStudyState.class);
        long frontier = currentState == null ? 0 : currentState.getMaxWatchedMillis();
        if (currentState != null && currentState.getCompletedAt() != null) return evidence(ctx, sessionId);
        if (pulse.sequence() < 1) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        boolean retryingLastPulse = duplicate && session.getLastVideoSequence() != null
                && pulse.sequence() == session.getLastVideoSequence();
        if (session.getLastVideoSequence() != null && pulse.sequence() <= session.getLastVideoSequence()
                && !retryingLastPulse)
            return evidence(ctx, sessionId);
        if (pulse.startMillis() < 0 || pulse.endMillis() < pulse.startMillis()
                || pulse.endMillis() > ctx.durationMillis())
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        Instant now = clock.instant();
        boolean firstVideoPulse = session.getLastHeartbeatAt() == null;
        long played = pulse.endMillis() - pulse.startMillis();
        // Opening the player can precede pressing Play by an arbitrary amount. For the first
        // pulse, validate the played segment itself and anchor its activity span to that segment,
        // rather than treating time spent waiting on the open player as watched time.
        long gap = firstVideoPulse ? played : Duration.between(session.getLastHeartbeatAt(), now).toMillis();
        boolean valid = pulse.playing() && pulse.visible() && !pulse.seeking()
                && gap >= 0 && gap <= MAX_ACTIVE_GAP_MILLIS
                && played > 0 && played <= Math.max(500, gap + 500)
                && pulse.startMillis() == frontier;
        String key = eventKey(userId, pulse.eventId());
        if (!duplicate) {
            ResourceStudyEvent event = new ResourceStudyEvent();
            event.setId(key); event.setUserId(userId); event.setStateId(ctx.stateId());
            event.setSessionId(sessionId); event.setKind("VIDEO_PULSE"); event.setReceivedAt(now);
            try { mongo.insert(event); }
            catch (DuplicateKeyException repeated) { existingEvent(ctx, sessionId, pulse.eventId(), "VIDEO_PULSE"); }
        }
        boolean advanced = false;
        if (valid) {
            Query stateCompare = Query.query(Criteria.where("_id").is(ctx.stateId())
                    .and("completedAt").is(null)
                    .orOperator(Criteria.where("maxWatchedMillis").is(frontier),
                            Criteria.where("maxWatchedMillis").exists(false),
                            Criteria.where("maxWatchedMillis").is(null)));
            Update stateUpdate = new Update().set("maxWatchedMillis", pulse.endMillis());
            if (meetsVideoThreshold(pulse.endMillis(), ctx.durationMillis())) {
                stateUpdate.set("completedAt", now).set("completionEvidenceType", "VIDEO_SEQUENTIAL");
            }
            ResourceStudyState updatedState = mongo.findAndModify(stateCompare, stateUpdate,
                    FindAndModifyOptions.options().returnNew(true), ResourceStudyState.class);
            advanced = updatedState != null;
            if (!advanced) {
                ResourceStudyState afterRace = mongo.findById(ctx.stateId(), ResourceStudyState.class);
                advanced = duplicate && afterRace != null && afterRace.getMaxWatchedMillis() >= pulse.endMillis();
            }
        }
        Query compare = Query.query(Criteria.where("_id").is(sessionId)
                .and("lastHeartbeatAt").is(session.getLastHeartbeatAt())
                .and("lastVideoSequence").is(session.getLastVideoSequence()).and("closedAt").is(null));
        Update update = new Update().set("lastHeartbeatAt", now).set("lastVideoPositionMillis", pulse.endMillis())
                .set("lastVideoSequence", pulse.sequence());
        if (!retryingLastPulse) mongo.findAndModify(compare, update,
                FindAndModifyOptions.options().returnNew(true), ResourceStudySession.class);
        if (advanced && valid) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(key)),
                    new Update().set("videoStartMillis", pulse.startMillis())
                            .set("videoEndMillis", pulse.endMillis()).set("creditedMillis", gap)
                            .set("activeStartAt", firstVideoPulse ? now.minusMillis(gap) : session.getLastHeartbeatAt())
                            .set("activeEndAt", now),
                    ResourceStudyEvent.class);
        }
        return evidence(ctx, sessionId);
    }

    public Evidence reachedEnd(String roadmapId, String nodeId, String resourceId, String allocationId,
                               String sessionId, String eventId, String userId) {
        requireEventId(eventId);
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        if (!ctx.readerTracked()) throw new AppException(ErrorCode.RESOURCE_STUDY_KIND_INVALID);
        if (NODE_CONTENT.equals(resourceId)) throw new AppException(ErrorCode.RESOURCE_STUDY_KIND_INVALID);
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
        if (NODE_CONTENT.equals(resourceId) || "VIDEO".equals(ctx.kind()))
            throw new AppException(ErrorCode.RESOURCE_STUDY_KIND_INVALID);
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

    /** Explicit content or PDF confirmation used while automatic reading tracking is temporarily disabled. */
    public Evidence confirmComplete(String roadmapId, String nodeId, String resourceId, String allocationId,
                                    String eventId, String userId) {
        requireEventId(eventId);
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        boolean nodeContent = NODE_CONTENT.equals(resourceId) && "CONTENT".equals(ctx.kind());
        boolean pdfResource = "PDF".equals(ctx.kind()) && ctx.readerTracked();
        if (!nodeContent && !pdfResource)
            throw new AppException(ErrorCode.RESOURCE_STUDY_KIND_INVALID);
        String eventKind = nodeContent ? "CONTENT_SELF_CONFIRMED" : "PDF_SELF_CONFIRMED";

        String eventKey = eventKey(userId, eventId);
        ResourceStudyEvent previousEvent = mongo.findById(eventKey, ResourceStudyEvent.class);
        if (previousEvent != null) {
            if (!ctx.stateId().equals(previousEvent.getStateId()) || previousEvent.getSessionId() != null
                    || !eventKind.equals(previousEvent.getKind())) invalidSession();
            return evidence(ctx, null);
        }

        Instant now = clock.instant();
        Query incompleteState = Query.query(Criteria.where("_id").is(ctx.stateId()).and("completedAt").is(null));
        Update completion = new Update().set("completedAt", now).set("completionEvidenceType", "SELF_CONFIRMED");
        var updated = mongo.updateFirst(incompleteState, completion, ResourceStudyState.class);
        if (updated.getMatchedCount() == 0) {
            ResourceStudyState current = mongo.findById(ctx.stateId(), ResourceStudyState.class);
            if (current != null && current.getCompletedAt() != null) return evidence(ctx, null);
            if (current == null) {
                Update initial = new Update()
                        .setOnInsert("userId", userId)
                        .setOnInsert("allocationId", ctx.allocationId())
                        .setOnInsert("roadmapId", roadmapId)
                        .setOnInsert("nodeId", nodeId)
                        .setOnInsert("resourceId", resourceId)
                        .setOnInsert("contentRevision", ctx.revision())
                        .setOnInsert("completedAt", now)
                        .setOnInsert("completionEvidenceType", "SELF_CONFIRMED");
                try {
                    mongo.upsert(Query.query(Criteria.where("_id").is(ctx.stateId())), initial, ResourceStudyState.class);
                } catch (DuplicateKeyException concurrentInsert) {
                    if (mongo.findById(ctx.stateId(), ResourceStudyState.class) == null) throw concurrentInsert;
                }
            }
        }

        ResourceStudyEvent event = new ResourceStudyEvent();
        event.setId(eventKey);
        event.setUserId(userId);
        event.setStateId(ctx.stateId());
        event.setKind(eventKind);
        event.setReceivedAt(now);
        try { mongo.insert(event); }
        catch (DuplicateKeyException duplicate) {
            ResourceStudyEvent accepted = mongo.findById(eventKey, ResourceStudyEvent.class);
            if (accepted == null || !ctx.stateId().equals(accepted.getStateId()) || accepted.getSessionId() != null
                    || !eventKind.equals(accepted.getKind())) invalidSession();
        }
        return evidence(ctx, null);
    }

    public Evidence close(String roadmapId, String nodeId, String resourceId, String allocationId,
                          String sessionId, String userId) {
        Context ctx = context(roadmapId, nodeId, resourceId, allocationId, userId);
        ResourceStudySession current = mongo.findById(sessionId, ResourceStudySession.class);
        if (current == null || !ctx.stateId().equals(current.getStateId()) || !userId.equals(current.getUserId()))
            invalidSession();
        if (NODE_CONTENT.equals(resourceId)) {
            initializeContentFields(ctx.stateId());
            closeContentSessionCheckpoint(ctx, sessionId);
        }
        if (current.getClosedAt() == null) {
            session(ctx, sessionId);
            mongo.updateFirst(Query.query(Criteria.where("_id").is(sessionId).and("closedAt").is(null)),
                    new Update().set("closedAt", clock.instant()), ResourceStudySession.class);
        }
        return evidence(ctx, sessionId);
    }

    private Evidence evidence(Context ctx, String sessionId) {
        ResourceStudyState state = mongo.findById(ctx.stateId(), ResourceStudyState.class);
        List<ResourceStudyEvent> events = mongo.find(Query.query(Criteria.where("stateId").is(ctx.stateId())),
                ResourceStudyEvent.class);
        long active = activeTimeMillis(events);
        Instant lastActive = events.stream().map(ResourceStudyEvent::getActiveEndAt)
                .filter(Objects::nonNull).max(Instant::compareTo).orElse(null);
        long resume = state == null ? 0 : state.getMaxWatchedMillis();
        List<NodeContentManifest.Block> manifest = NODE_CONTENT.equals(ctx.resourceId()) ? manifest(ctx).blocks() : List.of();
        Map<String, Long> contentBlocks = state == null || state.getContentBlockMillis() == null
                ? Map.of() : state.getContentBlockMillis();
        long totalWeight = manifest.stream().mapToLong(NodeContentManifest.Block::requiredMillis).sum();
        long completedWeight = manifest.stream().filter(block -> contentBlocks.getOrDefault(
                        Integer.toString(block.blockIndex()), 0L) >= block.requiredMillis())
                .mapToLong(NodeContentManifest.Block::requiredMillis).sum();
        ContentLocation location = state == null || state.getContentBlockIndex() == null
                && state.getContentBlockOffset() == null && state.getContentScrollOffset() == null ? null
                : new ContentLocation(state.getContentBlockIndex(), state.getContentBlockOffset(), state.getContentScrollOffset());
        return new Evidence(ctx.revision(), state == null ? null : state.getOpenedAt(),
                state == null ? null : state.getCompletedAt(), state == null ? null : state.getReachedEndAt(),
                state == null ? null : state.getLastReadPosition(),
                state == null ? null : state.getCompletionEvidenceType(), active, lastActive,
                ctx.readerTracked(), sessionId, resume, ctx.durationMillis(),
                "VIDEO".equals(ctx.kind()) && ctx.durationMillis() > 0, resume,
                state == null ? null : state.getPdfPageCount(), validPdfPages(state),
                state == null ? java.util.Map.of() : state.getPdfPages() == null ? java.util.Map.of() : state.getPdfPages(),
                resume, manifest, contentBlocks, completedWeight, totalWeight, location);
    }

    private long coverage(String stateId) {
        return coverage(mongo.find(Query.query(Criteria.where("stateId").is(stateId)), ResourceStudyEvent.class));
    }

    public static boolean meetsVideoThreshold(long maxWatchedMillis, long duration) {
        return duration > 0 && maxWatchedMillis >= 0
                && java.math.BigInteger.valueOf(maxWatchedMillis).multiply(java.math.BigInteger.valueOf(5))
                        .compareTo(java.math.BigInteger.valueOf(duration).multiply(java.math.BigInteger.valueOf(4))) >= 0;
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
        String contentHtml = null;
        if (NODE_CONTENT.equals(resourceId)) {
            if (node.getContent() == null || node.getContent().isBlank())
                throw new AppException(ErrorCode.RESOURCE_NOT_FOUND);
            kind = "CONTENT"; contentIdentity = node.getContent(); contentHtml = node.getContent(); tracked = true;
        } else {
            ResourceNode resource = node.getResources() == null ? null : node.getResources().stream()
                    .filter(r -> resourceId.equals(r.getResourceId())).findFirst().orElse(null);
            if (resource == null && allocationId != null && !allocationId.isBlank()) {
                var placement = mongo.findOne(Query.query(Criteria.where("_id").is(resourceId)
                        .and("allocationId").is(allocationId).and("roadmapId").is(roadmapId)
                        .and("scope").is("NODE").and("nodeId").is(nodeId).and("active").is(true)),
                        com.techmap.classes.ClassResourcePlacement.class);
                if (placement != null) resource = placement.getResource();
            }
            if (resource == null) throw new AppException(ErrorCode.RESOURCE_NOT_FOUND);
            kind = resource.getKind();
            contentIdentity = resource.getFileId() != null ? resource.getFileId() : resource.getUrl();
            tracked = "PDF".equals(kind) && resource.getFileId() != null;
            if ("VIDEO".equals(kind) && resource.getFileId() != null) {
                IStorageGrpcClient.VideoMetadata metadata = storage.getVideoMetadata(resource.getFileId());
                if (metadata != null) durationMillis = metadata.durationMillis();
            }
        }
        String revision = contentRevisionFor(resourceId, kind, contentIdentity);
        String scope = allocationId == null || allocationId.isBlank() ? "SELF:" + roadmapId : "ALLOCATION:" + allocationId;
        String id = digest(userId + "\n" + scope + "\n" + roadmapId + "\n" + nodeId
                + "\n" + resourceId + "\n" + revision);
        return new Context(id, revision, kind, tracked, userId,
                allocationId == null || allocationId.isBlank() ? null : allocationId,
                roadmapId, nodeId, resourceId, durationMillis, contentHtml);
    }

    private static String digest(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    /** Stable identity shared by current evidence reads and batch progress projections. */
    public static String contentRevisionFor(String resourceId, String kind, String contentIdentity) {
        return digest(resourceId + "\n" + kind + "\n" + contentIdentity);
    }

    private static String eventKey(String userId, String eventId) { return digest(userId + ":" + eventId); }
    private static void requireEventId(String eventId) {
        try { UUID.fromString(eventId); }
        catch (Exception invalid) { throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
    }
    private static void invalidSession() { throw new AppException(ErrorCode.RESOURCE_STUDY_SESSION_INVALID); }
}
