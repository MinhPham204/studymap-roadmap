package com.techmap.roadmap.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.ResourceStudyEvent;
import com.techmap.roadmap.entity.ResourceStudySession;
import com.techmap.roadmap.entity.ResourceStudyState;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.grpc.client.IStorageGrpcClient;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.shared.exception.AppException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.utility.DockerImageName;

class NodeContentStudyMongoTest {
    private static final String CONTENT = "<h2>One</h2><h2>Two</h2><h2>Three</h2><h2>Four</h2><h2>Five</h2>"
            + "<h2>Six</h2><h2>Seven</h2><h2>Eight</h2><h2>Nine</h2><h2>Ten</h2>";

    private static final MongoDBContainer MONGO = new MongoDBContainer(DockerImageName.parse("mongo:7"));
    private static boolean dockerAvailable;

    @BeforeAll
    static void startMongo() {
        try { MONGO.start(); dockerAvailable = true; }
        catch (RuntimeException unavailable) { dockerAvailable = false; }
    }

    @AfterAll
    static void stopMongo() { if (MONGO.isRunning()) MONGO.stop(); }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-11-07T00:00:00Z");
        synchronized void advanceMillis(long millis) { now = now.plusMillis(millis); }
        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public synchronized Instant instant() { return now; }
    }

    @Test
    void getAndOpenWithoutValidReadingDoNotCreateActivity() {
        Assumptions.assumeTrue(dockerAvailable, "Docker is unavailable for Mongo integration test");
        try (MongoClient client = MongoClients.create(MONGO.getReplicaSetUrl())) {
            MongoTemplate mongo = new MongoTemplate(client, "content_read_" + UUID.randomUUID().toString().replace("-", ""));
            try {
                Fixture fixture = fixture(mongo);
                var evidence = fixture.service().get("roadmap", "node", ResourceStudyService.NODE_CONTENT, null, "student");
                assertThat(evidence.sessionId()).isNull();
                assertThat(evidence.openedAt()).isNull();
                assertThat(evidence.contentManifest()).hasSize(10);
                assertThat(mongo.count(org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("resourceId")
                                .is(ResourceStudyService.NODE_CONTENT)), ResourceStudyState.class)).isZero();
                assertThatThrownBy(() -> fixture.service().open("roadmap", "node", ResourceStudyService.NODE_CONTENT,
                        null, id(), "student")).isInstanceOf(AppException.class);
                assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), ResourceStudySession.class)).isZero();
                assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(), ResourceStudyEvent.class)).isZero();
            } finally { mongo.getDb().drop(); }
        }
    }

    @Test
    void cumulativeCoverageIsIdempotentAndCompletesAtExactlyNinetyPercent() {
        Assumptions.assumeTrue(dockerAvailable, "Docker is unavailable for Mongo integration test");
        try (MongoClient client = MongoClients.create(MONGO.getReplicaSetUrl())) {
            MongoTemplate mongo = new MongoTemplate(client, "content_coverage_" + UUID.randomUUID().toString().replace("-", ""));
            try {
                Fixture fixture = fixture(mongo);
                var manifest = fixture.service().get("roadmap", "node", ResourceStudyService.NODE_CONTENT, null, "student");
                String session = fixture.service().open("roadmap", "node", ResourceStudyService.NODE_CONTENT, null,
                        id(), new ResourceStudyService.ContentStartEvidence(manifest.contentRevision(), 0, true, true),
                        "student").sessionId();
                assertThat(session).isNotBlank();

                assertThatThrownBy(() -> fixture.service().position("roadmap", "node", ResourceStudyService.NODE_CONTENT,
                        null, session, snapshot(id(), 1, manifest.contentRevision(), 9, 3_000), "student"))
                        .isInstanceOf(AppException.class); // no time can be sent from before session creation

                fixture.clock().advanceMillis(27_000);
                String eventId = id();
                var completed = fixture.service().position("roadmap", "node", ResourceStudyService.NODE_CONTENT,
                        null, session, snapshot(eventId, 1, manifest.contentRevision(), 9, 3_000), "student");
                assertThat(completed.contentTotalWeightMillis()).isEqualTo(30_000);
                assertThat(completed.contentCompletedWeightMillis()).isEqualTo(27_000);
                assertThat(completed.completedAt()).isEqualTo(fixture.clock().instant());
                assertThat(completed.contentBlockMillis()).hasSize(9);

                var retry = fixture.service().position("roadmap", "node", ResourceStudyService.NODE_CONTENT,
                        null, session, snapshot(eventId, 1, manifest.contentRevision(), 9, 3_000), "student");
                assertThat(retry.contentCompletedWeightMillis()).isEqualTo(27_000);
                assertThat(mongo.count(org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("stateId").is(
                                mongo.findById(session, ResourceStudySession.class).getStateId())
                                .and("kind").is("CONTENT_ACTIVITY")), ResourceStudyEvent.class)).isEqualTo(1);
                var review = fixture.service().open("roadmap", "node", ResourceStudyService.NODE_CONTENT, null,
                        id(), new ResourceStudyService.ContentStartEvidence(manifest.contentRevision(), 0, true, true),
                        "student");
                assertThat(review.sessionId()).isNull();
            } finally { mongo.getDb().drop(); }
        }
    }

    @Test
    void concurrentSessionsMergeDifferentBlocksAndCloseTombstoneRejectsLateActivity() throws Exception {
        Assumptions.assumeTrue(dockerAvailable, "Docker is unavailable for Mongo integration test");
        try (MongoClient client = MongoClients.create(MONGO.getReplicaSetUrl())) {
            MongoTemplate mongo = new MongoTemplate(client, "content_sessions_" + UUID.randomUUID().toString().replace("-", ""));
            try {
                Fixture fixture = fixture(mongo);
                var service = fixture.service();
                var manifest = service.get("roadmap", "node", ResourceStudyService.NODE_CONTENT, null, "student");
                var start = new ResourceStudyService.ContentStartEvidence(manifest.contentRevision(), 0, true, true);
                String first = service.open("roadmap", "node", ResourceStudyService.NODE_CONTENT, null, id(), start, "student").sessionId();
                String second = service.open("roadmap", "node", ResourceStudyService.NODE_CONTENT, null, id(), start, "student").sessionId();
                fixture.clock().advanceMillis(3_000);

                var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
                try {
                    var firstResult = pool.submit(() -> service.position("roadmap", "node", ResourceStudyService.NODE_CONTENT,
                            null, first, snapshot(id(), 1, manifest.contentRevision(), 0, 3_000), "student"));
                    var secondResult = pool.submit(() -> service.position("roadmap", "node", ResourceStudyService.NODE_CONTENT,
                            null, second, snapshot(id(), 1, manifest.contentRevision(), 1, 3_000), "student"));
                    firstResult.get(); secondResult.get();
                } finally { pool.shutdownNow(); }

                var merged = service.get("roadmap", "node", ResourceStudyService.NODE_CONTENT, null, "student");
                assertThat(merged.contentBlockMillis()).containsEntry("0", 3_000L).containsEntry("1", 3_000L);
                service.close("roadmap", "node", ResourceStudyService.NODE_CONTENT, null, first, "student");
                assertThatThrownBy(() -> service.position("roadmap", "node", ResourceStudyService.NODE_CONTENT,
                        null, first, snapshot(id(), 2, manifest.contentRevision(), 0, 3_000), "student"))
                        .isInstanceOf(AppException.class);
            } finally { mongo.getDb().drop(); }
        }
    }

    private ResourceStudyService.Position snapshot(String eventId, long sequence, String revision,
            int blockIndex, long millis) {
        return new ResourceStudyService.Position(eventId, 0, 0, 0, true, true, false, null, null, sequence,
                revision, List.of(new ResourceStudyService.ContentBlockSnapshot(blockIndex, millis)),
                new ResourceStudyService.ContentLocation(blockIndex, 0.25, 0.1));
    }

    private Fixture fixture(MongoTemplate mongo) {
        new ResourceStudyIndexes(mongo).ensure();
        mongo.save(RoadmapPublishedCurrent.builder().roadmapId("roadmap").publishEventId("published")
                .nodes(List.of(Node.builder().nodeId("node").content(CONTENT).build())).build());
        RoadMapRepository roadmaps = mock(RoadMapRepository.class);
        RoadMap roadmap = RoadMap.builder().scope(EAccessStatusRoadmap.PUBLIC).build(); roadmap.setId("roadmap");
        when(roadmaps.findById("roadmap")).thenReturn(Optional.of(roadmap));
        MutableClock clock = new MutableClock();
        return new Fixture(new ResourceStudyService(mongo, roadmaps, mock(ClassRoadmapAllocationService.class),
                mock(IStorageGrpcClient.class), clock), clock);
    }

    private record Fixture(ResourceStudyService service, MutableClock clock) { }
    private static String id() { return UUID.randomUUID().toString(); }
}
