package com.techmap.classes;

import com.techmap.learning.entity.*;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.context.WebApplicationContext;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(StudyProgressApiIntegrationTest.Config.class)
@WebAppConfiguration
@EnabledIfEnvironmentVariable(named = "C1_TEST_MONGO_URI", matches = ".+")
class StudyProgressApiIntegrationTest {
    @Configuration
    @Import({ClassAllocationApiIntegrationTest.Config.class, StudyPlanService.class, StudyController.class,
            com.techmap.learning.service.impl.QuestionServiceImpl.class, com.techmap.learning.controller.QuestionController.class})
    static class Config {
        @Bean MutableClock clock() { return new MutableClock(); }
        @Bean StudyEvidenceService evidence(MongoTemplate mongo, ClassAllocationService allocations, StudyPlanService plans, ClassService classes, MutableClock clock) {
            return new StudyEvidenceService(mongo, allocations, plans, classes, clock);
        }
        @Bean StudyProgressService progress(MongoTemplate mongo, ClassAllocationService allocations, PublishedVersionService versions,
                                            StudyPlanService plans, StudyEvidenceService evidence, ClassService classes, MutableClock clock) {
            return new StudyProgressService(mongo, allocations, versions, plans, evidence, classes, clock);
        }
    }
    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-11-01T00:00:00Z");
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return now; }
        void advance(long seconds) { now = now.plusSeconds(seconds); }
    }
    @Autowired WebApplicationContext context;
    @Autowired MongoTemplate mongo;
    @Autowired ClassService classes;
    @Autowired ClassGroupService groups;
    @Autowired PublishedVersionService versions;
    @Autowired ClassAllocationService allocations;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper mapper;
    @Autowired com.techmap.roadmap.messaging.NotificationStreamPublisher publisher;
    @Autowired StudyPlanService plans;
    @Autowired StudyEvidenceService evidence;
    @Autowired StudyProgressService progress;
    @Autowired AllocationLearningAccess access;
    @Autowired MutableClock clock;
    ClassAllocationApiIntegrationTest fixture;
    AllocationDtos.AllocationResponse allocation;

    @BeforeEach void setup() {
        clock.now = Instant.parse("2026-11-01T00:00:00Z");
        fixture = new ClassAllocationApiIntegrationTest(); fixture.context = context; fixture.mongo = mongo;
        fixture.classes = classes; fixture.groups = groups; fixture.versions = versions; fixture.allocations = allocations;
        fixture.mapper = mapper; fixture.publisher = publisher; fixture.setup();
        allocation = fixture.allocate(fixture.a);
    }
    @AfterEach void cleanup() { fixture.cleanup(); }
    private StudyPlan configure(Set<String> required) {
        var plan = plans.get(allocation.classId(), allocation.allocationId(), allocation.versionId(), "t1");
        var activities = plan.getActivities().stream().map(a -> new StudyPlan.Activity(a.key(), a.kind(), a.nodeId() == null ? "n1" : a.nodeId(),
                a.title(), a.url(), required.contains(a.key()), a.kind().equals("VIDEO") ? 90 : 0, a.quizIds())).toList();
        return plans.save(allocation.classId(), allocation.allocationId(), allocation.versionId(), new StudyPlan.SaveRequest(activities, plan.getRevision()), "t1");
    }
    private StudyEvidenceService.Evidence beat(String key, Double position, boolean playing, String eventId) {
        return evidence.heartbeat(allocation.classId(), allocation.allocationId(), allocation.versionId(),
                new StudyEvidenceService.Heartbeat(eventId, key, clock.instant(), position, playing, 1), "s1");
    }
    private StudyEvidenceService.Evidence beat(String key, Double position, boolean playing) { return beat(key, position, playing, UUID.randomUUID().toString()); }
    private StudyProgressService.Progress mine() { return progress.get(allocation.classId(), allocation.allocationId(), allocation.versionId(), "s1", "s1"); }
    private String studyPath() { return "/api/classes/" + allocation.classId() + "/legacy-allocations/" + allocation.allocationId() + "/study/" + allocation.versionId(); }

    @Test void documentRequiresThirtyActiveSecondsAndExplicitConfirmationWithIdempotentEvents() {
        configure(Set.of("LESSON:n1"));
        beat("LESSON:n1", null, false); clock.advance(29);
        assertThat(beat("LESSON:n1", null, false).readingMillis()).isEqualTo(29_000);
        assertThatThrownBy(() -> evidence.confirm(allocation.classId(), allocation.allocationId(), allocation.versionId(), "LESSON:n1", "s1")).isInstanceOf(AppException.class);
        clock.advance(1); String event = UUID.randomUUID().toString();
        assertThat(beat("LESSON:n1", null, false, event).readingMillis()).isEqualTo(30_000);
        clock.advance(30); assertThat(beat("LESSON:n1", null, false, event).readingMillis()).isEqualTo(30_000);
        assertThat(mine().completedNodes()).isZero();
        var confirmed = evidence.confirm(allocation.classId(), allocation.allocationId(), allocation.versionId(), "LESSON:n1", "s1");
        assertThat(confirmed.openedAt()).isBefore(confirmed.confirmedAt()); assertThat(mine().completedNodes()).isEqualTo(1);
    }

    @Test void idleAndSwitchingAllocationNeverInflateReadingTime() {
        configure(Set.of("LESSON:n1")); beat("LESSON:n1", null, false); clock.advance(121);
        assertThat(beat("LESSON:n1", null, false).readingMillis()).isZero();
        var other = fixture.allocate(fixture.b);
        var p = plans.get(other.classId(), other.allocationId(), other.versionId(), "t1");
        plans.save(other.classId(), other.allocationId(), other.versionId(), new StudyPlan.SaveRequest(p.getActivities(), null), "t1");
        clock.advance(10);
        evidence.heartbeat(other.classId(), other.allocationId(), other.versionId(), new StudyEvidenceService.Heartbeat(UUID.randomUUID().toString(), "LESSON:n1", clock.instant(), null, false, 1), "s1");
        clock.advance(10); assertThat(beat("LESSON:n1", null, false).readingMillis()).isZero();
        clock.advance(10); assertThat(beat("LESSON:n1", null, false).readingMillis()).isEqualTo(10_000);
        assertThat(progress.get(other.classId(), other.allocationId(), other.versionId(), "s1", "s1").activeMillis()).isZero();
    }

    @Test void videoSeekAndReplayDoNotPassUntilExactlyTwoThirdsAndApiGateIsEnforced() throws Exception {
        var draft = mongo.findById("r1", com.techmap.roadmap.entity.RoadMap.class);
        draft.getNodes().getFirst().setContent("<video src=\"https://example.invalid/demo.mp4\"></video>"); mongo.save(draft);
        var v = versions.publish("r1", new AllocationDtos.PublishRequest(List.of("q1"), List.of(), List.of(), true), "t1");
        allocation = allocations.switchVersion(allocation.classId(), allocation.allocationId(), new AllocationDtos.SwitchRequest(v.versionId(), List.of("QUIZ:q1"), allocation.revision()), "t1");
        configure(Set.of("VIDEO:n1:0", "QUIZ:q1"));
        String start = fixture.learning(allocation) + "/quizzes/q1/start";
        fixture.mvc.perform(post(start).with(fixture.as("s1", "STUDENT"))).andExpect(status().isForbidden());
        beat("VIDEO:n1:0", 0.0, true); clock.advance(30); assertThat(beat("VIDEO:n1:0", 30.0, true).coveredSeconds()).isEqualTo(30);
        clock.advance(1); assertThat(beat("VIDEO:n1:0", 60.0, true).coveredSeconds()).isEqualTo(30);
        clock.advance(1); beat("VIDEO:n1:0", 0.0, true);
        clock.advance(30); assertThat(beat("VIDEO:n1:0", 30.0, true).coveredSeconds()).isEqualTo(30);
        fixture.mvc.perform(post(start).with(fixture.as("s1", "STUDENT"))).andExpect(status().isForbidden());
        clock.advance(30); var exact = beat("VIDEO:n1:0", 60.0, true); assertThat(exact.coveredSeconds()).isEqualTo(60); assertThat(exact.satisfied()).isTrue();
        fixture.mvc.perform(post(start).with(fixture.as("s1", "STUDENT"))).andExpect(status().isOk());
        clock.advance(1); assertThat(beat("VIDEO:n1:0", 61.0, true).coveredSeconds()).isEqualTo(61);
    }

    @Test void highestQuizScorePassesAtFiftyAndOptionalActivitiesDoNotBlock() {
        configure(Set.of("QUIZ:q1"));
        var scope = new LearningScope(allocation.classId(), allocation.allocationId(), allocation.versionId(), "q1");
        var quiz = access.quiz(scope, "s1");
        var low = QuizAttempt.builder().studentId("s1").score(BigDecimal.valueOf(49)).submittedAt(LocalDateTime.ofInstant(clock.instant(), ZoneId.systemDefault())).build(); low.setQuiz(quiz); mongo.insert(low);
        assertThat(mine().completedNodes()).isZero();
        var passed = QuizAttempt.builder().studentId("s1").score(BigDecimal.valueOf(50)).submittedAt(low.getSubmittedAt()).build(); passed.setQuiz(quiz); mongo.insert(passed);
        assertThat(mine().completedNodes()).isEqualTo(1);
        assertThat(mine().activities().stream().filter(a -> a.activity().key().equals("QUIZ:q1")).findFirst().get().score()).isEqualTo(50);
        assertThat(mine().nodes().getFirst().missing()).isEmpty();
    }

    @Test void pendingAssignmentCompletesThenRejectRequiresResubmissionWithoutMixingClasses() throws Exception {
        configure(Set.of("ASSIGNMENT:assignment1"));
        var submitted = fixture.postStudent(fixture.learning(allocation) + "/assignments/assignment1/submit", Map.of("textContent", "Answer", "fileIds", List.of()));
        assertThat(mine().completedNodes()).isEqualTo(1); assertThat(mine().activities().stream().anyMatch(StudyProgressService.ActivityState::pendingGrading)).isTrue();
        String reject = fixture.learning(allocation) + "/assignments/assignment1/submissions/" + submitted.get("id").asText() + "/reject";
        fixture.mvc.perform(post(reject).with(fixture.as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content("{\"feedback\":\"Try again\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.status").value("REJECTED"));
        assertThat(mine().completedNodes()).isZero();
        fixture.postStudent(fixture.learning(allocation) + "/assignments/assignment1/submit", Map.of("textContent", "Revised", "fileIds", List.of()));
        assertThat(mine().completedNodes()).isEqualTo(1);
    }

    @Test void requiredQuestionCannotBeOmittedAndRejectedSubmitDoesNotPersistScore() throws Exception {
        var quiz = mongo.findById("q1", Quiz.class); quiz.getQuestions().getFirst().setRequiredBeforeSubmit(true); mongo.save(quiz);
        var v = versions.publish("r1", new AllocationDtos.PublishRequest(List.of("q1"), List.of(), List.of(), true), "t1");
        allocation = allocations.switchVersion(allocation.classId(), allocation.allocationId(), new AllocationDtos.SwitchRequest(v.versionId(), List.of("QUIZ:q1"), allocation.revision()), "t1");
        var started = fixture.postStudent(fixture.learning(allocation) + "/quizzes/q1/start", null);
        String attempt = started.get("attemptId").asText();
        fixture.mvc.perform(post(fixture.learning(allocation) + "/quizzes/q1/attempts/" + attempt + "/submit").with(fixture.as("s1", "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"answers\":[{\"questionId\":\"question\",\"selectedOptionId\":\"\"}]}"))
                .andExpect(status().isBadRequest());
        assertThat(mongo.findById(attempt, QuizAttempt.class).getSubmittedAt()).isNull();
        assertThat(started.get("questions").get(0).get("requiredBeforeSubmit").asBoolean()).isTrue();
    }

    @Test void privateProgressAndPlanWritesRejectIdSubstitutionAndRevokedMembers() throws Exception {
        configure(Set.of("LESSON:n1"));
        fixture.mvc.perform(get(studyPath() + "/progress").param("studentId", "s2").with(fixture.as("s1", "STUDENT"))).andExpect(status().isForbidden());
        fixture.mvc.perform(get(studyPath() + "/progress").param("studentId", "s1").with(fixture.as("t2", "TEACHER"))).andExpect(status().isForbidden());
        classes.leave(allocation.classId(), "s1");
        assertThatThrownBy(() -> beat("LESSON:n1", null, false)).isInstanceOf(AppException.class);
        assertThatThrownBy(this::mine).isInstanceOf(AppException.class);
    }

    @Test void emptyAndDecorativeRoadmapsHaveZeroLessonsAndNeverDivideByZero() {
        var draft = mongo.findById("r1", com.techmap.roadmap.entity.RoadMap.class);
        draft.getNodes().getFirst().setNodeType(com.techmap.roadmap.enums.ENodeType.NO_TOPIC_NODE); mongo.save(draft);
        assertThatThrownBy(() -> versions.publish("r1", new AllocationDtos.PublishRequest(List.of("q1"), List.of(), List.of(), true), "t1")).isInstanceOf(AppException.class);
        var v = versions.publish("r1", new AllocationDtos.PublishRequest(List.of(), List.of(), List.of(), true), "t1");
        allocation = allocations.switchVersion(allocation.classId(), allocation.allocationId(), new AllocationDtos.SwitchRequest(v.versionId(), List.of(), allocation.revision()), "t1");
        var p = plans.get(allocation.classId(), allocation.allocationId(), allocation.versionId(), "t1");
        plans.save(allocation.classId(), allocation.allocationId(), allocation.versionId(), new StudyPlan.SaveRequest(p.getActivities(), null), "t1");
        assertThat(mine().totalNodes()).isZero(); assertThat(mine().percent()).isZero();
    }

    @Test void teacherQuestionFlagPersistsAndIsFrozenAtPublication() throws Exception {
        var quiz = mongo.findById("q1", Quiz.class); quiz.setVisible(false); mongo.save(quiz);
        fixture.mvc.perform(post("/api/v1/quizzes/q1/questions").with(fixture.as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"questionText\":\"Required response?\",\"questionType\":\"MULTIPLE_CHOICE\",\"requiredBeforeSubmit\":true,\"options\":[{\"optionText\":\"Yes\",\"isCorrect\":true},{\"optionText\":\"No\",\"isCorrect\":false}]}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.result.requiredBeforeSubmit").value(true));
        var published = versions.publish("r1", new AllocationDtos.PublishRequest(List.of("q1"), List.of(), List.of(), true), "t1");
        assertThat(versions.require(published.versionId()).getQuizzes().getFirst().getQuestions().getFirst().getRequiredBeforeSubmit()).isTrue();
        assertThat(versions.require(allocation.versionId()).getQuizzes().getFirst().getQuestions().getFirst().getRequiredBeforeSubmit()).isFalse();
    }

    @Test void flashcardSessionCannotFinishWithoutReviewingItsCards() throws Exception {
        configure(Set.of("FLASHCARD:f1"));
        var session = fixture.postStudent(fixture.learning(allocation) + "/flashcards/f1/start", null);
        fixture.mvc.perform(post(fixture.learning(allocation) + "/flashcards/f1/sessions/" + session.get("id").asText() + "/complete")
                .with(fixture.as("s1", "STUDENT"))).andExpect(status().isBadRequest());
        assertThat(mine().completedNodes()).isZero();
    }

    @Test void opaqueResourceNeedsExplicitClassificationAndCannotChangeSourceUrl() {
        var draft = mongo.findById("r1", com.techmap.roadmap.entity.RoadMap.class);
        draft.getNodes().getFirst().setResources(List.of(com.techmap.roadmap.entity.ResourceNode.builder().title("Resource").url("https://example.invalid/opaque").build())); mongo.save(draft);
        var v = versions.publish("r1", new AllocationDtos.PublishRequest(List.of("q1"), List.of(), List.of(), true), "t1");
        allocation = allocations.switchVersion(allocation.classId(), allocation.allocationId(), new AllocationDtos.SwitchRequest(v.versionId(), List.of("QUIZ:q1"), allocation.revision()), "t1");
        var p = plans.get(allocation.classId(), allocation.allocationId(), allocation.versionId(), "t1");
        assertThatThrownBy(() -> plans.save(allocation.classId(), allocation.allocationId(), allocation.versionId(), new StudyPlan.SaveRequest(p.getActivities(), null), "t1")).isInstanceOf(AppException.class);
        var classified = p.getActivities().stream().map(x -> x.kind().equals("UNCLASSIFIED") ? new StudyPlan.Activity(x.key(), "DOCUMENT", x.nodeId(), x.title(), x.url(), true, 0, List.of()) : x).toList();
        var saved = plans.save(allocation.classId(), allocation.allocationId(), allocation.versionId(), new StudyPlan.SaveRequest(classified, null), "t1");
        var forged = saved.getActivities().stream().map(x -> x.key().startsWith("RESOURCE:") ? new StudyPlan.Activity(x.key(), x.kind(), x.nodeId(), x.title(), "https://example.invalid/changed", x.required(), 0, x.quizIds()) : x).toList();
        assertThatThrownBy(() -> plans.save(allocation.classId(), allocation.allocationId(), allocation.versionId(), new StudyPlan.SaveRequest(forged, saved.getRevision()), "t1")).isInstanceOf(AppException.class);
    }
}
