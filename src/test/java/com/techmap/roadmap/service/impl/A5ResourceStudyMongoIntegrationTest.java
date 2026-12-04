package com.techmap.roadmap.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.Classroom;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.ResourceStudyState;
import com.techmap.roadmap.entity.ResourceStudyEvent;
import com.techmap.roadmap.entity.ResourceStudySession;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.grpc.client.IStorageGrpcClient;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs only with A5_TEST_MONGO_URI pointing to an isolated disposable MongoDB. */
@EnabledIfEnvironmentVariable(named = "A5_TEST_MONGO_URI", matches = ".+")
class A5ResourceStudyMongoIntegrationTest {
    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-11-07T00:00:00Z");
        void advance(long seconds) { now = now.plusSeconds(seconds); }
        public ZoneId getZone() { return ZoneId.of("UTC"); }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return now; }
    }

    @Test
    void pdfSessionsKeepFirstMilestonesAndDoNotCrossClassOrRevision() {
        try (MongoClient client = MongoClients.create(System.getenv("A5_TEST_MONGO_URI"))) {
            MongoTemplate mongo = new MongoTemplate(client, "a5_pdf_" + UUID.randomUUID().toString().replace("-", ""));
            try {
                var fixture = fixture(mongo);
                ResourceStudyService service = fixture.service();
                String openEvent = id();
                String first = service.open("roadmap", "node", "pdf", "class-a", openEvent, "student").sessionId();
                assertThat(service.open("roadmap", "node", "pdf", "class-a", openEvent, "student").sessionId())
                        .isEqualTo(first);
                for (int page = 1; page <= 4; page++) service.position("roadmap", "node", "pdf", "class-a", first,
                        pdfSnapshot(page, 31, 2500), "student");
                assertThat(service.get("roadmap", "node", "pdf", "class-a", "student").validPdfPages()).isZero();
                service.close("roadmap", "node", "pdf", "class-a", first, "student");
                String second = service.open("roadmap", "node", "pdf", "class-a", id(), "student").sessionId();
                assertThat(second).isNotEqualTo(first);
                service.position("roadmap", "node", "pdf", "class-a", second, pdfSnapshot(1, 992, 5000), "student");
                service.position("roadmap", "node", "pdf", "class-a", second, pdfSnapshot(1, 992, 5000), "student");
                for (int page = 2; page <= 9; page++) service.position("roadmap", "node", "pdf", "class-a", second,
                        pdfSnapshot(page, 1023, 5000), "student");
                var done = service.get("roadmap", "node", "pdf", "class-a", "student");
                assertThat(done.completedAt()).isNotNull();
                assertThat(done.reachedEndAt()).isNull();
                assertThat(done.lastReadPosition()).isNull();
                assertThat(done.completionEvidenceType()).isEqualTo("PDF_PAGE_COVERAGE");
                assertThat(done.validPdfPages()).isEqualTo(9);
                assertThat(done.pdfPageCount()).isEqualTo(10);
                assertThat(done.pdfPages().get("1").viewedZones()).isEqualTo(1023);
                assertThat(done.pdfPages().get("1").qualifiedMillis()).isEqualTo(5000);
                String stateId = mongo.findById(second, ResourceStudySession.class).getStateId();
                assertThat(mongo.count(org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("stateId").is(stateId)
                                .and("kind").is("POSITION")), ResourceStudyEvent.class)).isZero();
                assertThatThrownBy(() -> service.position("roadmap", "node", "pdf", "class-a", "wrong-session",
                        pdfSnapshot(10, 1023, 5000), "student"))
                        .isInstanceOf(com.techmap.shared.exception.AppException.class);
                String docxSession = service.open("roadmap", "node", "docx", "class-a", id(), "student").sessionId();
                var selfConfirmed = service.complete("roadmap", "node", "docx", "class-a", docxSession, id(), "student");
                assertThat(selfConfirmed.completionEvidenceType()).isEqualTo("SELF_CONFIRMED");
                assertThat(selfConfirmed.reachedEndAt()).isNull();
                String videoSession = service.open("roadmap", "node", "video", "class-a", id(), "student").sessionId();
                assertThatThrownBy(() -> service.complete("roadmap", "node", "video", "class-a", videoSession, id(), "student"))
                        .isInstanceOf(com.techmap.shared.exception.AppException.class);
                assertThat(service.get("roadmap", "node", "pdf", "class-b", "student").completedAt()).isNull();
                assertThat(service.get("roadmap", "node", "pdf", null, "student").completedAt()).isNull();
                mongo.save(published("file-new"));
                var changed = service.get("roadmap", "node", "pdf", "class-a", "student");
                assertThat(changed.contentRevision()).isNotEqualTo(done.contentRevision());
                assertThat(changed.completedAt()).isNull();
            } finally { mongo.getDb().drop(); }
        }
    }

    private ResourceStudyService.Position pdfSnapshot(int page, int mask, int millis) {
        return new ResourceStudyService.Position(null, 0, 0, 0, true, true, false, 10,
                List.of(new ResourceStudyService.PdfPageSnapshot(page, mask, millis)));
    }

    @Test
    void videoFrontierAdvancesSequentiallyAndCompletesAtEightyPercent() {
        try (MongoClient client = MongoClients.create(System.getenv("A5_TEST_MONGO_URI"))) {
            MongoTemplate mongo = new MongoTemplate(client, "a5_video_" + UUID.randomUUID().toString().replace("-", ""));
            try {
                var fixture = fixture(mongo);
                var service = fixture.service();
                String session = service.open("roadmap", "node", "video", "class-a", id(), "student").sessionId();
                fixture.clock().advance(3);
                var below = service.videoPulse("roadmap", "node", "video", "class-a", session,
                        new ResourceStudyService.VideoPulse(id(), 1, 0, 3000, true, true, true, false), "student");
                assertThat(below.coveredMillis()).isEqualTo(3000);
                assertThat(below.maxWatchedMillis()).isEqualTo(3000);
                assertThat(below.completedAt()).isNull();
                fixture.clock().advance(3);
                String secondEvent = id();
                var exact = service.videoPulse("roadmap", "node", "video", "class-a", session,
                        new ResourceStudyService.VideoPulse(secondEvent, 2, 3000, 6000, true, true, true, false), "student");
                assertThat(exact.coveredMillis()).isEqualTo(6000);
                assertThat(exact.completedAt()).isNull();
                var duplicate = service.videoPulse("roadmap", "node", "video", "class-a", session,
                        new ResourceStudyService.VideoPulse(secondEvent, 2, 3000, 6000, true, true, true, false), "student");
                assertThat(duplicate.coveredMillis()).isEqualTo(6000);
                fixture.clock().advance(3);
                var completed = service.videoPulse("roadmap", "node", "video", "class-a", session,
                        new ResourceStudyService.VideoPulse(id(), 3, 6000, 7200, true, true, true, false), "student");
                assertThat(completed.maxWatchedMillis()).isEqualTo(7200);
                assertThat(completed.completedAt()).isNotNull();
                fixture.clock().advance(3);
                service.videoPulse("roadmap", "node", "video", "class-a", session,
                        new ResourceStudyService.VideoPulse(id(), 4, 0, 3000, true, true, true, false), "student");
                var replay = service.videoPulse("roadmap", "node", "video", "class-a", session,
                        new ResourceStudyService.VideoPulse(id(), 5, 6000, 7200, true, true, true, false), "student");
                assertThat(replay.coveredMillis()).isEqualTo(7200);
                fixture.clock().advance(1);
                var hidden = service.videoPulse("roadmap", "node", "video", "class-a", session,
                        new ResourceStudyService.VideoPulse(id(), 6, 7200, 8000, true, false, false, false), "student");
                assertThat(hidden.coveredMillis()).isEqualTo(7200);
                var outOfOrder = service.videoPulse("roadmap", "node", "video", "class-a", session,
                        new ResourceStudyService.VideoPulse(id(), 2, 7200, 8000, true, true, true, false), "student");
                assertThat(outOfOrder.coveredMillis()).isEqualTo(7200);
                fixture.clock().advance(1);
                var tooFast = service.videoPulse("roadmap", "node", "video", "class-a", session,
                        new ResourceStudyService.VideoPulse(id(), 7, 7200, 9000, true, true, true, false), "student");
                assertThat(tooFast.coveredMillis()).isEqualTo(7200);
                assertThat(service.get("roadmap", "node", "video", "class-b", "student").coveredMillis()).isZero();
            } finally { mongo.getDb().drop(); }
        }
    }

    @Test
    void waitingBeforeFirstPlayDoesNotInvalidateOrInflateVideoActivity() {
        try (MongoClient client = MongoClients.create(System.getenv("A5_TEST_MONGO_URI"))) {
            MongoTemplate mongo = new MongoTemplate(client, "a5_video_idle_" + UUID.randomUUID().toString().replace("-", ""));
            try {
                var fixture = fixture(mongo);
                var service = fixture.service();
                String session = service.open("roadmap", "node", "video", "class-a", id(), "student").sessionId();
                fixture.clock().advance(60);
                var first = service.videoPulse("roadmap", "node", "video", "class-a", session,
                        new ResourceStudyService.VideoPulse(id(), 1, 0, 3000, true, true, true, false), "student");
                assertThat(first.maxWatchedMillis()).isEqualTo(3000);
                assertThat(first.activeStudyMillis()).isEqualTo(3000);
            } finally { mongo.getDb().drop(); }
        }
    }

    @Test
    void teacherConfiguresExplicitPublishedAndClassVideosAndRemovedVideoFailsClosed() {
        try (MongoClient client = MongoClients.create(System.getenv("A5_TEST_MONGO_URI"))) {
            MongoTemplate mongo = new MongoTemplate(client, "a5_gate_" + UUID.randomUUID().toString().replace("-", ""));
            try {
                RoadmapPublishedCurrent current = published("file-pdf");
                current.setAttachments(List.of(RoadmapActivityAttachment.builder()
                        .logicalActivityId("logical").scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node")
                        .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz")
                        .position(0).build()));
                mongo.insert(current);
                IStorageGrpcClient storage = mock(IStorageGrpcClient.class);
                when(storage.getVideoMetadata("file-video")).thenReturn(
                        new IStorageGrpcClient.VideoMetadata("file-video", "video/mp4", 9000));
                ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
                VideoQuizGateService gates = new VideoQuizGateService(mongo, storage, allocations);
                assertThat(gates.requirements("roadmap", "quiz", null)).isEmpty();
                gates.configurePublished("roadmap", "logical", List.of("video"));
                assertThat(gates.requirements("roadmap", "quiz", null)).extracting(VideoQuizGateService.RequiredVideo::resourceId)
                        .containsExactly("video");

                ClassRoadmapAllocation allocation = ClassRoadmapAllocation.builder()
                        .id("allocation").classId("class").roadmapId("roadmap").build();
                when(allocations.requireTeacherAllocation("allocation", "teacher")).thenReturn(allocation);
                mongo.insert(ClassActivityPlacement.builder().id("placement").allocationId("allocation")
                        .roadmapId("roadmap").scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node")
                        .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz")
                        .active(true).build());
                assertThat(gates.requirements("roadmap", "quiz", "allocation")).isEmpty();
                gates.configurePlacement("class", "allocation", "placement", List.of("video"), "teacher");
                assertThat(gates.requirements("roadmap", "quiz", "allocation")).hasSize(1);

                ClassRoadmapAllocation secondAllocation = ClassRoadmapAllocation.builder()
                        .id("allocation-two").classId("class").roadmapId("roadmap").build();
                when(allocations.requireTeacherAllocation("allocation-two", "teacher")).thenReturn(secondAllocation);
                mongo.insert(ClassActivityPlacement.builder().id("placement-two").allocationId("allocation-two")
                        .roadmapId("roadmap").scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node")
                        .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz")
                        .active(true).build());
                gates.configurePlacement("class", "allocation-two", "placement-two", List.of(), "teacher");
                assertThat(gates.requirements("roadmap", "quiz", "allocation-two")).isEmpty();
                assertThat(gates.requirements("roadmap", "quiz", "allocation")).hasSize(1);

                ClassRoadmapAllocation classOnlyAllocation = ClassRoadmapAllocation.builder()
                        .id("allocation-class-only").classId("class").roadmapId("roadmap").build();
                when(allocations.requireTeacherAllocation("allocation-class-only", "teacher"))
                        .thenReturn(classOnlyAllocation);
                mongo.insert(ClassActivityPlacement.builder().id("legacy-placement")
                        .allocationId("allocation-class-only").roadmapId("roadmap")
                        .scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node")
                        .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("legacy-quiz")
                        .requiredVideoResourceIds(List.of("video")).active(true).build());
                assertThat(gates.requirements("roadmap", "legacy-quiz", "allocation-class-only")).hasSize(1);
                assertThatThrownBy(() -> gates.requirements("roadmap", "legacy-quiz", null))
                        .isInstanceOf(RuntimeException.class);

                current = mongo.findById("roadmap", RoadmapPublishedCurrent.class);
                current.setNodes(List.of(Node.builder().nodeId("node").resources(List.of(
                        ResourceNode.builder().resourceId("video").kind("VIDEO").title("External")
                                .url("https://example.invalid/video").build())).build()));
                mongo.save(current);
                assertThatThrownBy(() -> gates.requirements("roadmap", "quiz", "allocation"))
                        .isInstanceOf(VideoQuizGateService.UnusableConfiguredVideo.class);
            } finally { mongo.getDb().drop(); }
        }
    }

    @Test
    void teacherGetsNodeActivityForCurrentAllocationLearnersWithoutDoubleCountingOverlap() {
        try (MongoClient client = MongoClients.create(System.getenv("A5_TEST_MONGO_URI"))) {
            MongoTemplate mongo = new MongoTemplate(client, "a5_teacher_activity_" + UUID.randomUUID().toString().replace("-", ""));
            try {
                var fixture = fixture(mongo);
                ClassRoadmapAllocation allocation = ClassRoadmapAllocation.builder().id("allocation")
                        .classId("class").roadmapId("roadmap").build();
                when(fixture.allocations().requireTeacherAllocation("allocation", "teacher")).thenReturn(allocation);
                Classroom classroom = new Classroom(); classroom.setId("class"); classroom.setOwnerId("teacher");
                classroom.setStudents(List.of(new Classroom.Student("student-a", "A", Instant.parse("2026-01-01T00:00:00Z")),
                        new Classroom.Student("student-b", "B", Instant.parse("2026-01-01T00:00:00Z"))));
                mongo.insert(classroom);
                Instant start = Instant.parse("2026-11-07T00:00:00Z");
                ResourceStudyState first = state("first", "student-a", "pdf", "revision-1", "allocation");
                ResourceStudyState second = state("second", "student-a", "video", "revision-1", "allocation");
                ResourceStudyState removedLearner = state("removed", "student-removed", "pdf", "revision-1", "allocation");
                mongo.insertAll(List.of(first, second, removedLearner));
                mongo.insertAll(List.of(activeEvent("first-event", first.getId(), "student-a", start, start.plusSeconds(10)),
                        activeEvent("second-event", second.getId(), "student-a", start.plusSeconds(5), start.plusSeconds(15))));

                var result = fixture.service().allocationNodeActivity("class", "allocation", "node", "teacher");

                assertThat(result).hasSize(2);
                assertThat(result.get(0).studentId()).isEqualTo("student-a");
                assertThat(result.get(0).activeStudyMillis()).isEqualTo(15_000);
                assertThat(result.get(0).lastActiveAt()).isEqualTo(start.plusSeconds(15));
                assertThat(result.get(0).resources()).hasSize(2);
                assertThat(result.get(1).studentId()).isEqualTo("student-b");
                assertThat(result.get(1).activeStudyMillis()).isZero();
                assertThatThrownBy(() -> fixture.service().allocationNodeActivity("other-class", "allocation", "node", "teacher"))
                        .isInstanceOf(RuntimeException.class);
            } finally { mongo.getDb().drop(); }
        }
    }

    private record Fixture(ResourceStudyService service, MutableClock clock,
                           ClassRoadmapAllocationService allocations) { }

    private Fixture fixture(MongoTemplate mongo) {
        new ResourceStudyIndexes(mongo).ensure();
        mongo.save(published("file-pdf"));
        RoadMapRepository roadmaps = mock(RoadMapRepository.class);
        RoadMap roadmap = RoadMap.builder().scope(EAccessStatusRoadmap.PUBLIC).build(); roadmap.setId("roadmap");
        when(roadmaps.findById("roadmap")).thenReturn(Optional.of(roadmap));
        IStorageGrpcClient storage = mock(IStorageGrpcClient.class);
        when(storage.getVideoMetadata("file-video")).thenReturn(new IStorageGrpcClient.VideoMetadata("file-video", "video/mp4", 9000));
        MutableClock clock = new MutableClock();
        ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
        return new Fixture(new ResourceStudyService(mongo, roadmaps, allocations, storage, clock), clock, allocations);
    }

    private static ResourceStudyState state(String id, String userId, String resourceId,
            String revision, String allocationId) {
        ResourceStudyState state = new ResourceStudyState(); state.setId(id); state.setUserId(userId);
        state.setAllocationId(allocationId); state.setRoadmapId("roadmap"); state.setNodeId("node");
        state.setResourceId(resourceId); state.setContentRevision(revision); state.setOpenedAt(Instant.parse("2026-11-07T00:00:00Z"));
        return state;
    }

    private static ResourceStudyEvent activeEvent(String id, String stateId, String userId, Instant start, Instant end) {
        ResourceStudyEvent event = new ResourceStudyEvent(); event.setId(id); event.setStateId(stateId);
        event.setUserId(userId); event.setSessionId("session-" + id); event.setKind("ACTIVITY");
        event.setReceivedAt(end); event.setActiveStartAt(start); event.setActiveEndAt(end);
        return event;
    }

    private static RoadmapPublishedCurrent published(String pdfFileId) {
        return RoadmapPublishedCurrent.builder().roadmapId("roadmap").publishEventId("published")
                .nodes(List.of(Node.builder().nodeId("node").resources(List.of(
                        ResourceNode.builder().resourceId("pdf").fileId(pdfFileId).kind("PDF").title("PDF").build(),
                        ResourceNode.builder().resourceId("docx").fileId("file-docx").kind("DOCX").title("Worksheet").build(),
                        ResourceNode.builder().resourceId("video").fileId("file-video").kind("VIDEO").title("Video").build()))
                        .build())).build();
    }

    private static String id() { return UUID.randomUUID().toString(); }
}

