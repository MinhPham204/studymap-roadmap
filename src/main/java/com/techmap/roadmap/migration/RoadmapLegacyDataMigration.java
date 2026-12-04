package com.techmap.roadmap.migration;

import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishEvent;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.RoadmapPublishedVersion;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/** Additive, explicitly invoked migration. It never deletes legacy Published versions or manufactures result snapshots. */
@RequiredArgsConstructor
public class RoadmapLegacyDataMigration {
    private final MongoTemplate mongo;

    public MigrationResult apply(String migrationId) {
        if (migrationId == null || migrationId.isBlank()) throw new IllegalArgumentException("migrationId is required");
        List<RoadmapPublishedVersion> legacy = mongo.find(Query.query(Criteria.where("versionNumber").exists(true)),
                RoadmapPublishedVersion.class);
        Map<String, RoadmapPublishedVersion> latestByRoadmap = legacy.stream()
                .filter(version -> version.getRoadmapId() != null)
                .collect(Collectors.toMap(RoadmapPublishedVersion::getRoadmapId, version -> version,
                        (left, right) -> left.getVersionNumber() >= right.getVersionNumber() ? left : right));
        int publishedCreated = 0;
        int eventsCreated = 0;
        for (Map.Entry<String, RoadmapPublishedVersion> entry : latestByRoadmap.entrySet()) {
            String roadmapId = entry.getKey();
            if (mongo.exists(Query.query(Criteria.where("_id").is(roadmapId)), RoadmapPublishedCurrent.class)) continue;
            RoadmapPublishedVersion source = entry.getValue();
            String eventId = "legacy-baseline:" + migrationId + ":" + roadmapId;
            List<String> allocations = mongo.find(Query.query(Criteria.where("roadmapId").is(roadmapId)),
                    ClassRoadmapAllocation.class).stream().map(ClassRoadmapAllocation::getId).toList();
            var baseline = RoadmapPublishedCurrent.OutboxEntry.builder().id(eventId).roadmapId(roadmapId)
                    .publishRequestId("legacy-migration:" + migrationId).eventType("LEGACY_MIGRATION_BASELINE")
                    .publishedEventId(eventId).checkpointId(source.getCheckpointId())
                    .checkpointSequence(source.getCheckpointSequence()).createdAt(Instant.now())
                    .deliveryStatus("SENT").affectedAllocationIds(allocations).changes(List.of()).build();
            RoadmapPublishedCurrent current = RoadmapPublishedCurrent.builder().roadmapId(roadmapId)
                    .migrationId(migrationId).publishEventId(eventId).publishRequestId("legacy-migration:" + migrationId)
                    .checkpointId(source.getCheckpointId()).checkpointSequence(source.getCheckpointSequence())
                    .name(source.getName()).description(source.getDescription()).nodes(source.getNodes())
                    .edges(source.getEdges()).category(source.getCategory()).attachments(List.of())
                    .publishedBy(source.getPublishedBy()).publishedAt(source.getPublishedAt())
                    .lastPublishRequestKey(eventId).lastPublishDeliveryStatus("SENT")
                    .lastPublishChanges(List.of()).outboxEntries(new ArrayList<>(List.of(baseline))).build();
            mongo.insert(current);
            RoadmapPublishEvent event = RoadmapPublishEvent.builder().id(eventId).roadmapId(roadmapId)
                    .migrationId(migrationId).publishRequestId("legacy-migration:" + migrationId)
                    .eventType("LEGACY_MIGRATION_BASELINE").publishedEventId(eventId)
                    .checkpointId(source.getCheckpointId()).checkpointSequence(source.getCheckpointSequence())
                    .createdAt(baseline.getCreatedAt()).deliveryStatus("SENT").affectedAllocationIds(allocations)
                    .changes(List.of()).build();
            mongo.insert(event);
            publishedCreated++;
            eventsCreated++;
            mongo.updateFirst(Query.query(Criteria.where("_id").is(roadmapId)
                            .and("baseRoadmapVersionId").is(source.getId())),
                    new Update().set("basePublishEventId", eventId).set("migrationId", migrationId), RoadmapDraft.class);
        }

        int allocationsBackfilled = 0;
        for (ClassRoadmapAllocation allocation : mongo.find(Query.query(Criteria.where("roadmapId").is(null)
                        .and("roadmapVersionId").ne(null)), ClassRoadmapAllocation.class)) {
            RoadmapPublishedVersion version = mongo.findOne(Query.query(Criteria.where("_id").is(allocation.getRoadmapVersionId())
                            .and("versionNumber").exists(true)),
                    RoadmapPublishedVersion.class);
            if (version == null || version.getRoadmapId() == null) continue;
            allocation.setRoadmapId(version.getRoadmapId());
            allocation.setMigrationId(migrationId);
            mongo.save(allocation);
            allocationsBackfilled++;
        }
        int resultsBackfilled = backfillResultRoadmapIds(migrationId, QuizAttempt.class);
        resultsBackfilled += backfillResultRoadmapIds(migrationId, AssignmentSubmission.class);
        return new MigrationResult(migrationId, publishedCreated, eventsCreated, allocationsBackfilled, resultsBackfilled);
    }

    private <T> int backfillResultRoadmapIds(String migrationId, Class<T> type) {
        int count = 0;
        for (T result : mongo.find(Query.query(Criteria.where("roadmapId").is(null)
                        .and("allocationId").ne(null)), type)) {
            String allocationId = result instanceof QuizAttempt attempt ? attempt.getAllocationId()
                    : ((AssignmentSubmission) result).getAllocationId();
            ClassRoadmapAllocation allocation = mongo.findById(allocationId, ClassRoadmapAllocation.class);
            if (allocation == null || allocation.getRoadmapId() == null) continue;
            String id = result instanceof QuizAttempt attempt ? attempt.getId() : ((AssignmentSubmission) result).getId();
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("roadmapId").is(null)),
                    new Update().set("roadmapId", allocation.getRoadmapId()).set("roadmapMigrationId", migrationId), type);
            count++;
        }
        return count;
    }

    public void rollback(String migrationId) {
        mongo.remove(Query.query(Criteria.where("migrationId").is(migrationId)), RoadmapPublishedCurrent.class);
        mongo.remove(Query.query(Criteria.where("migrationId").is(migrationId)), RoadmapPublishEvent.class);
        mongo.updateMulti(Query.query(Criteria.where("migrationId").is(migrationId)),
                new Update().unset("roadmapId").unset("migrationId"), ClassRoadmapAllocation.class);
        mongo.updateMulti(Query.query(Criteria.where("migrationId").is(migrationId)),
                new Update().unset("basePublishEventId").unset("migrationId"), RoadmapDraft.class);
        mongo.updateMulti(Query.query(Criteria.where("roadmapMigrationId").is(migrationId)),
                new Update().unset("roadmapId").unset("roadmapMigrationId"), QuizAttempt.class);
        mongo.updateMulti(Query.query(Criteria.where("roadmapMigrationId").is(migrationId)),
                new Update().unset("roadmapId").unset("roadmapMigrationId"), AssignmentSubmission.class);
    }

    public record MigrationResult(String migrationId, int currentPublishedCreated, int baselineEventsCreated,
                                  int allocationsBackfilled, int resultsBackfilled) { }
}
