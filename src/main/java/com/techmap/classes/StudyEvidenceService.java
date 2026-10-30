package com.techmap.classes;

import com.techmap.learning.entity.LearningScope;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;

@Service
public class StudyEvidenceService {
    private final MongoTemplate mongo;
    private final ClassAllocationService allocations;
    private final StudyPlanService plans;
    private final ClassService classes;
    private final Clock clock;
    @Autowired
    public StudyEvidenceService(MongoTemplate mongo, ClassAllocationService allocations, StudyPlanService plans, ClassService classes) {
        this(mongo, allocations, plans, classes, Clock.systemUTC());
    }
    StudyEvidenceService(MongoTemplate mongo, ClassAllocationService allocations, StudyPlanService plans, ClassService classes, Clock clock) {
        this.mongo = mongo; this.allocations = allocations; this.plans = plans; this.classes = classes; this.clock = clock;
    }
    public record Heartbeat(String eventId, String activityKey, Instant interactedAt, Double position, boolean playing, double playbackRate) {}
    public record Evidence(Instant openedAt, Instant confirmedAt, long readingMillis, double coveredSeconds, boolean satisfied) {}

    public Evidence heartbeat(String classId, String allocationId, String versionId, Heartbeat request, String userId) {
        var a = allocations.access(classId, allocationId, userId, true);
        if (classes.detail(classId, userId).owner() || !a.getVersionId().equals(versionId)) denied();
        var now = clock.instant();
        if (request == null || request.eventId() == null || !request.eventId().matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                || request.interactedAt() == null || request.interactedAt().isAfter(now) || request.interactedAt().isBefore(now.minusSeconds(120))) invalid();
        var plan = plans.resolve(a, versionId);
        var activity = activity(plan, request.activityKey());
        // An allocated flashcard session can be studied before completion requirements are configured.
        // Its heartbeat records engagement only; it does not approve the plan or complete an activity.
        if (!plan.isConfigured() && !activity.kind().equals("FLASHCARD"))
            throw new AppException(ErrorCode.STUDY_PLAN_REQUIRED);
        if (request.position() != null && (!Double.isFinite(request.position()) || request.position() < 0 || !Double.isFinite(request.playbackRate()) || request.playbackRate() <= 0 || request.playbackRate() > 16)) invalid();
        var scope = new LearningScope(classId, allocationId, versionId, activity.key());
        var event = new StudyEvent(); event.setId(userId + ":" + request.eventId().toLowerCase(Locale.ROOT));
        event.setUserId(userId); event.setScope(scope); event.setNodeId(activity.nodeId()); event.setReceivedAt(now);
        try { mongo.insert(event); }
        catch (DuplicateKeyException duplicate) {
            var existing = mongo.findById(event.getId(), StudyEvent.class);
            if (existing == null || !scope.equals(existing.getScope())) invalid();
            return evidence(scope, activity, userId);
        }
        var cursorQuery = Query.query(Criteria.where("_id").is(userId).orOperator(Criteria.where("receivedAt").lte(now), Criteria.where("receivedAt").is(null)));
        var update = new Update().set("scope", scope).set("receivedAt", now).set("position", request.position())
                .set("playing", request.playing()).set("playbackRate", request.playbackRate());
        StudyCursor previous = null;
        try { previous = mongo.findAndModify(cursorQuery, update, FindAndModifyOptions.options().upsert(true), StudyCursor.class); }
        catch (DuplicateKeyException newerEventAlreadyWon) { /* A delayed request must not move the cursor backward. */ }
        if (previous != null && scope.equals(previous.getScope()) && previous.getReceivedAt() != null) {
            long elapsed = Duration.between(previous.getReceivedAt(), now).toMillis();
            if (elapsed >= 0 && elapsed <= 120_000) {
                event.setCreditedMillis(elapsed);
                if (activity.kind().equals("VIDEO") && previous.isPlaying() && previous.getPosition() != null && request.position() != null) {
                    double delta = request.position() - previous.getPosition();
                    double rate = Math.max(previous.getPlaybackRate(), request.playbackRate());
                    if (delta >= 0 && delta <= elapsed / 1000.0 * rate + 0.25) {
                        event.setRangeStart(Math.min(activity.durationSeconds(), previous.getPosition()));
                        event.setRangeEnd(Math.min(activity.durationSeconds(), request.position()));
                    }
                }
            }
        }
        mongo.save(event);
        if (activity.kind().equals("DOCUMENT") || activity.kind().equals("VIDEO")) {
            mongo.upsert(Query.query(Criteria.where("_id").is(resourceId(scope, userId))),
                    new Update().setOnInsert("userId", userId).setOnInsert("scope", scope).setOnInsert("openedAt", now), StudyResourceState.class);
        }
        return evidence(scope, activity, userId);
    }

    public Evidence confirm(String classId, String allocationId, String versionId, String key, String userId) {
        var a = allocations.access(classId, allocationId, userId, true);
        if (!a.getVersionId().equals(versionId) || classes.detail(classId, userId).owner()) denied();
        var activity = activity(plans.resolve(a, versionId), key);
        var scope = new LearningScope(classId, allocationId, versionId, key);
        var e = evidence(scope, activity, userId);
        if (!activity.kind().equals("DOCUMENT") || e.openedAt() == null || e.readingMillis() < 30_000)
            throw new AppException(ErrorCode.READING_TIME_REQUIRED);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(resourceId(scope, userId)).and("confirmedAt").is(null)),
                new Update().set("confirmedAt", clock.instant()), StudyResourceState.class);
        return evidence(scope, activity, userId);
    }

    public Evidence evidence(LearningScope scope, StudyPlan.Activity activity, String userId) {
        var state = mongo.findById(resourceId(scope, userId), StudyResourceState.class);
        var events = events(scope.allocationId(), scope.versionId(), userId).stream()
                .filter(e -> e.getScope().contentId().equals(scope.contentId())).toList();
        long millis = events.stream().mapToLong(StudyEvent::getCreditedMillis).sum();
        double covered = union(events.stream().filter(e -> e.getRangeStart() != null && e.getRangeEnd() != null)
                .map(e -> new double[] {e.getRangeStart(), e.getRangeEnd()}).toList());
        boolean satisfied = activity.kind().equals("VIDEO") ? activity.durationSeconds() > 0 && covered * 3 + 1e-6 >= activity.durationSeconds() * 2
                : state != null && state.getConfirmedAt() != null;
        return new Evidence(state == null ? null : state.getOpenedAt(), state == null ? null : state.getConfirmedAt(), millis, covered, satisfied);
    }

    public List<StudyEvent> events(String allocationId, String versionId, String userId) {
        return mongo.find(Query.query(Criteria.where("scope.allocationId").is(allocationId).and("scope.versionId").is(versionId)
                .and("userId").is(userId)), StudyEvent.class);
    }

    public void assertQuizReady(LearningScope scope, String userId) {
        var a = allocations.access(scope.classId(), scope.allocationId(), userId, true);
        var plan = plans.resolve(a, scope.versionId());
        for (var video : plan.getActivities()) {
            if (!video.kind().equals("VIDEO") || !video.quizIds().contains("QUIZ:" + scope.contentId())) continue;
            if (!plan.isConfigured() || !evidence(new LearningScope(scope.classId(), scope.allocationId(), scope.versionId(), video.key()), video, userId).satisfied())
                throw new AppException(ErrorCode.VIDEO_COVERAGE_REQUIRED);
        }
    }

    public static double union(List<double[]> intervals) {
        var sorted = intervals.stream().filter(r -> r.length == 2 && r[1] > r[0])
                .sorted(Comparator.comparingDouble(r -> r[0])).toList();
        double total = 0, end = 0;
        for (var range : sorted) { total += Math.max(0, range[1] - Math.max(end, range[0])); end = Math.max(end, range[1]); }
        return total;
    }
    private StudyPlan.Activity activity(StudyPlan plan, String key) {
        return plan.getActivities().stream().filter(a -> Objects.equals(a.key(), key)).findFirst()
                .orElseThrow(() -> new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID));
    }
    private String resourceId(LearningScope scope, String userId) { return userId + ":" + scope.instanceId(); }
    private void invalid() { throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID); }
    private void denied() { throw new AppException(ErrorCode.FORBIDDEN); }
}
