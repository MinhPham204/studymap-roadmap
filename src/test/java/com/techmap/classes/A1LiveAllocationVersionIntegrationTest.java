package com.techmap.classes;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.learning.dto.request.RequestRedoRequest;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.repository.QuizAttemptRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.service.LearningActivityHistoryService;
import com.techmap.learning.service.LearningRedoRequirementService;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import com.techmap.learning.service.impl.QuizServiceImpl;
import com.techmap.shared.exception.AppException;
import com.techmap.learning.mapper.QuizMapper;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.repository.support.MongoRepositoryFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Opt-in integration rehearsal against the current Published/allocation contract in an isolated database. */
@EnabledIfEnvironmentVariable(named = "A1_LIVE_MONGO_URI", matches = ".+")
class A1LiveAllocationVersionIntegrationTest {
    @Test
    void allocationReadsCurrentPublishedAndClassOverrideKeepsOldQuizEvidence() throws Exception {
        String uri = System.getenv("A1_LIVE_MONGO_URI");
        String database = "current_published_" + UUID.randomUUID().toString().replace("-", "");
        try (MongoClient client = MongoClients.create(uri)) {
            JsonNode fixture = readSyntheticFixture();
            String roadmapId = fixture.path("roadmap").path("roadmapId").asText();
            String teacherId = fixture.path("roadmap").path("ownerId").asText();
            String classAId = fixture.path("allocations").get(0).path("classId").asText();
            String classBId = fixture.path("allocations").get(1).path("classId").asText();
            String studentId = "student-fixture-01";
            String nodeId = fixture.path("roadmap").path("currentPublished").path("nodes").get(0).path("nodeId").asText();
            String publishEventId = fixture.path("roadmap").path("currentPublished").path("publishEventId").asText();
            String oldQuizId = fixture.path("evidence").get(0).path("assetId").asText();
            String logicalActivityId = fixture.path("evidence").get(0).path("logicalActivityId").asText();
            String copiedQuizId = "quiz-class-copy-fixture-01";
            MongoTemplate mongo = new MongoTemplate(client, database);
            RoadMapRepository roadmaps = mock(RoadMapRepository.class);
            RoadmapVersionService versions = new RoadmapVersionService(mongo, null,
                    new ObjectMapper().findAndRegisterModules());
            ClassRoadmapAllocationService allocations = new ClassRoadmapAllocationService(mongo, roadmaps, versions);
            RoadMap roadmap = RoadMap.builder().ownerId(teacherId).permissions(List.of()).build();
            roadmap.setId(roadmapId);
            when(roadmaps.findByIdAndIsDeletedFalse(roadmap.getId())).thenReturn(Optional.of(roadmap));

            Classroom first = classroom(classAId, teacherId, studentId);
            Classroom second = classroom(classBId, teacherId, studentId);
            mongo.insert(first); mongo.insert(second);
            var oldQuiz = Quiz.builder().title("Published quiz").teacherId(teacherId).visible(false).build();
            oldQuiz.setId(oldQuizId); mongo.insert(oldQuiz);
            var copiedQuiz = Quiz.builder().title("Corrected quiz").teacherId(teacherId).visible(false).build();
            copiedQuiz.setId(copiedQuizId); mongo.insert(copiedQuiz);
            RoadmapActivityAttachment shared = RoadmapActivityAttachment.builder().logicalActivityId(logicalActivityId)
                    .scope(RoadmapActivityAttachment.Scope.NODE).nodeId(nodeId)
                    .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId(oldQuiz.getId()).position(0).build();
            mongo.insert(RoadmapPublishedCurrent.builder().roadmapId(roadmap.getId()).publishEventId(publishEventId)
                    .name("Current Published").nodes(List.of(com.techmap.roadmap.entity.Node.builder().nodeId(nodeId).build()))
                    .attachments(List.of(shared)).build());

            var allocationA = allocations.create(first.getId(), roadmap.getId(), teacherId);
            var allocationB = allocations.create(second.getId(), roadmap.getId(), teacherId);
            assertThat(allocationA.roadmapVersionId()).isNull();
            assertThat(allocationB.roadmapVersionId()).isNull();
            assertThat(allocations.requireLearnerAllocationForRoadmap(allocationA.allocationId(), roadmap.getId(), studentId)
                    .getRoadmapVersionId()).isNull();

            var placementService = new ClassActivityPlacementService(mongo, allocations, versions);
            QuizAttempt oldAttempt = QuizAttempt.builder().quizId(oldQuiz.getId()).assetId(oldQuiz.getId())
                    .allocationId(allocationA.allocationId()).roadmapId(roadmap.getId())
                    .logicalActivityId(logicalActivityId).contentSnapshotJson(fixture.path("evidence").get(0)
                            .path("contentSnapshot").toString()).studentId(studentId).studentName("Learner")
                    .attemptNumber(1).startedAt(LocalDateTime.now()).submittedAt(LocalDateTime.now()).build();
            oldAttempt.setQuiz(oldQuiz); mongo.insert(oldAttempt);
            var override = placementService.overridePublishedActivity(first.getId(), allocationA.allocationId(), logicalActivityId,
                    new OverridePublishedActivityRequest("change-1", oldQuiz.getId(), copiedQuiz.getId(),
                            RoadmapActivityAttachment.AssetType.QUIZ), teacherId);
            assertThat(override.isOverridesSharedActivity()).isTrue();
            assertThat(override.getLogicalActivityId()).isEqualTo(logicalActivityId);

            QuizRepository quizzes = mock(QuizRepository.class);
            when(quizzes.findByIdAndNotDeleted(org.mockito.ArgumentMatchers.anyString())).thenAnswer(invocation ->
                    Optional.ofNullable(mongo.findById(invocation.getArgument(0), Quiz.class)));
            QuizServiceImpl quizService = new QuizServiceImpl(quizzes, mock(QuizAttemptRepository.class), mock(QuizMapper.class),
                    roadmaps, mock(IProfileGrpcClient.class), allocations, placementService, versions,
                    mock(RoadmapAssetMutationGuard.class));
            @SuppressWarnings("unchecked")
            List<Quiz> classOne = (List<Quiz>) ReflectionTestUtils.invokeMethod(quizService, "getPublishedQuizAssets",
                    roadmap.getId(), allocationA.allocationId(), studentId, null);
            @SuppressWarnings("unchecked")
            List<Quiz> classTwo = (List<Quiz>) ReflectionTestUtils.invokeMethod(quizService, "getPublishedQuizAssets",
                    roadmap.getId(), allocationB.allocationId(), studentId, null);
            assertThat(classOne).extracting(Quiz::getId).containsExactly(copiedQuiz.getId());
            assertThat(classTwo).extracting(Quiz::getId).containsExactly(oldQuiz.getId());

            var redo = new LearningRedoRequirementService(mongo, allocations).request(first.getId(), allocationA.allocationId(),
                    new RequestRedoRequest(logicalActivityId, "change-1", RoadmapActivityAttachment.AssetType.QUIZ,
                            copiedQuiz.getId(), List.of(studentId), "Corrected quiz content"), teacherId);
            assertThat(redo).hasSize(1);
            var history = new LearningActivityHistoryService(mongo, allocations)
                    .forStudent(first.getId(), allocationA.allocationId(), logicalActivityId, studentId);
            assertThat(history).singleElement().satisfies(item -> {
                assertThat(item.assetId()).isEqualTo(oldQuiz.getId());
                assertThat(item.title()).isEqualTo("Published quiz");
            });
            QuizAttempt persistedOld = mongo.findById(oldAttempt.getId(), QuizAttempt.class);
            assertThat(persistedOld.getAssetId()).isEqualTo(oldQuiz.getId());
            assertThat(persistedOld.getContentSnapshotJson()).isEqualTo(fixture.path("evidence").get(0)
                    .path("contentSnapshot").toString());

            String raceActivityId = "activity-first-override-race";
            String raceCopyOneId = "quiz-race-copy-01";
            String raceCopyTwoId = "quiz-race-copy-02";
            var raceSharedAttachment = RoadmapActivityAttachment.builder().logicalActivityId(raceActivityId)
                    .scope(RoadmapActivityAttachment.Scope.NODE).nodeId(nodeId)
                    .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId(oldQuiz.getId()).position(1).build();
            mongo.updateFirst(Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id")
                            .is(roadmap.getId())), new org.springframework.data.mongodb.core.query.Update()
                            .push("attachments", raceSharedAttachment), RoadmapPublishedCurrent.class);
            Quiz raceCopyOne = Quiz.builder().title("Concurrent copy one").teacherId(teacherId).visible(false).build();
            raceCopyOne.setId(raceCopyOneId);
            Quiz raceCopyTwo = Quiz.builder().title("Concurrent copy two").teacherId(teacherId).visible(false).build();
            raceCopyTwo.setId(raceCopyTwoId);
            mongo.insert(raceCopyOne);
            mongo.insert(raceCopyTwo);

            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            try (ExecutorService workers = Executors.newFixedThreadPool(2)) {
                var firstWrite = workers.submit(() -> attemptOverride(placementService, second.getId(), allocationB.allocationId(),
                        raceActivityId, "race-request-1", oldQuiz.getId(), raceCopyOneId, teacherId, ready, start));
                var secondWrite = workers.submit(() -> attemptOverride(placementService, second.getId(), allocationB.allocationId(),
                        raceActivityId, "race-request-2", oldQuiz.getId(), raceCopyTwoId, teacherId, ready, start));
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                start.countDown();
                assertThat(List.of(firstWrite.get(10, TimeUnit.SECONDS), secondWrite.get(10, TimeUnit.SECONDS)))
                        .containsExactlyInAnyOrder(true, false);
            }
            long overrides = mongo.count(Query.query(org.springframework.data.mongodb.core.query.Criteria.where("allocationId")
                    .is(allocationB.allocationId()).and("logicalActivityId").is(raceActivityId)
                    .and("overridesSharedActivity").is(true).and("active").is(true)), ClassActivityPlacement.class);
            assertThat(overrides).isEqualTo(1);
        } finally {
            try (MongoClient cleanup = MongoClients.create(uri)) { cleanup.getDatabase(database).drop(); }
        }
    }

    private Classroom classroom(String id, String owner, String student) {
        Classroom value = new Classroom(); value.setId(id); value.setName(id); value.setOwnerId(owner);
        value.setStudents(List.of(new Classroom.Student(student, "Learner", Instant.now())));
        return value;
    }

    private boolean attemptOverride(ClassActivityPlacementService service, String classId, String allocationId,
            String logicalActivityId, String requestId, String expectedAssetId, String newAssetId, String teacherId,
            CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) throw new AssertionError("Concurrent override test did not start");
        try {
            service.overridePublishedActivity(classId, allocationId, logicalActivityId,
                    new OverridePublishedActivityRequest(requestId, expectedAssetId, newAssetId,
                            RoadmapActivityAttachment.AssetType.QUIZ), teacherId);
            return true;
        } catch (AppException conflict) {
            return false;
        }
    }

    private JsonNode readSyntheticFixture() throws Exception {
        Path fromModule = Path.of("..", "openspec", "changes", "author-named-roadmap-variants-with-reusable-content",
                "fixtures", "current-published-transition.json").normalize();
        Path fromRoot = Path.of("openspec", "changes", "author-named-roadmap-variants-with-reusable-content",
                "fixtures", "current-published-transition.json").normalize();
        Path fixture = Files.exists(fromModule) ? fromModule : fromRoot;
        if (!Files.exists(fixture)) {
            Path archived = Path.of("openspec", "changes", "archive",
                    "2026-10-29-author-named-roadmap-variants-with-reusable-content", "fixtures",
                    "current-published-transition.json");
            fixture = Files.exists(archived) ? archived : Path.of("..").resolve(archived).normalize();
        }
        Assumptions.assumeTrue(Files.exists(fixture), "Synthetic fixture is available in the root OpenSpec change");
        return new ObjectMapper().readTree(Files.readAllBytes(fixture));
    }
}
