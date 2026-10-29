package com.techmap.classes;

import com.techmap.learning.entity.*;
import com.techmap.learning.enums.ESubmissionStatus;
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

@SpringJUnitConfig(ClassDashboardApiIntegrationTest.Config.class)
@WebAppConfiguration
@EnabledIfEnvironmentVariable(named = "C1_TEST_MONGO_URI", matches = ".+")
class ClassDashboardApiIntegrationTest {
    @Configuration
    @Import({StudyProgressApiIntegrationTest.Config.class, ClassDashboardController.class})
    static class Config {
        @Bean ClassDashboardService dashboard(MongoTemplate mongo, ClassService classes, ClassAllocationService allocations,
                                              StudyProgressService progress, StudyProgressApiIntegrationTest.MutableClock clock) {
            return new ClassDashboardService(mongo, classes, allocations, progress, clock);
        }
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
    @Autowired AllocationLearningAccess access;
    @Autowired ClassDashboardService dashboard;
    @Autowired StudyProgressApiIntegrationTest.MutableClock clock;
    ClassAllocationApiIntegrationTest fixture;
    AllocationDtos.AllocationResponse allocation;
    @BeforeEach void setup() {
        clock.now = Instant.parse("2026-11-01T00:00:00Z");
        fixture = new ClassAllocationApiIntegrationTest(); fixture.context = context; fixture.mongo = mongo; fixture.classes = classes;
        fixture.groups = groups; fixture.versions = versions; fixture.allocations = allocations; fixture.mapper = mapper; fixture.publisher = publisher;
        fixture.setup(); allocation = fixture.allocate(fixture.a); configure(allocation, "QUIZ:q1");
    }
    @AfterEach void cleanup() { fixture.cleanup(); }
    private void configure(AllocationDtos.AllocationResponse a, String required) {
        var p = plans.get(a.classId(), a.allocationId(), a.versionId(), "t1");
        plans.save(a.classId(), a.allocationId(), a.versionId(), new StudyPlan.SaveRequest(p.getActivities().stream().map(x ->
                new StudyPlan.Activity(x.key(), x.kind(), x.nodeId() == null ? "n1" : x.nodeId(), x.title(), x.url(), x.key().equals(required), x.durationSeconds(), x.quizIds())).toList(), p.getRevision()), "t1");
    }
    private QuizAttempt attempt(AllocationDtos.AllocationResponse a, String studentId, int score) {
        var scope = new LearningScope(a.classId(), a.allocationId(), a.versionId(), "q1");
        var q = access.quiz(scope, studentId);
        var attempt = QuizAttempt.builder().studentId(studentId).studentName(studentId).score(BigDecimal.valueOf(score))
                .startedAt(LocalDateTime.ofInstant(clock.instant().minusSeconds(60), ZoneId.systemDefault()))
                .submittedAt(LocalDateTime.ofInstant(clock.instant(), ZoneId.systemDefault())).build();
        attempt.setQuiz(q); return mongo.insert(attempt);
    }
    private String path() { return "/api/classes/" + allocation.classId() + "/dashboard"; }

    @Test void highestScoreAndSubmittedOnlyMeanUseWholeRosterForProgress() {
        attempt(allocation, "s1", 40); attempt(allocation, "s1", 80);
        var report = dashboard.report(allocation.classId(), "t1");
        assertThat(report.averageQuizScore()).isEqualTo(80); assertThat(report.quizContributors()).isEqualTo(1);
        assertThat(report.rosterSize()).isEqualTo(2); assertThat(report.progressDenominator()).isEqualTo(2); assertThat(report.averageProgress()).isEqualTo(50);
        assertThat(report.students().stream().filter(s -> s.studentId().equals("s2")).findFirst().get().averageQuizScore()).isNull();
        assertThat(report.sources().getFirst().versionId()).isEqualTo(allocation.versionId()); assertThat(report.window()).isEqualTo("ALL_TIME");
    }

    @Test void otherClassesAndHistoricalVersionsDoNotChangeCurrentScores() {
        attempt(allocation, "s1", 80); var other = fixture.allocate(fixture.b); configure(other, "QUIZ:q1"); attempt(other, "s1", 100);
        assertThat(dashboard.report(allocation.classId(), "t1").averageQuizScore()).isEqualTo(80);
        var next = versions.publish("r1", new AllocationDtos.PublishRequest(List.of("q1"), List.of(), List.of(), true), "t1");
        allocations.switchVersion(allocation.classId(), allocation.allocationId(), new AllocationDtos.SwitchRequest(next.versionId(), List.of("QUIZ:q1"), allocation.revision()), "t1");
        assertThat(dashboard.report(allocation.classId(), "t1").averageQuizScore()).isNull();
        assertThat(dashboard.report(other.classId(), "t1").averageQuizScore()).isEqualTo(100);
        assertThat(dashboard.lastActivity(allocation.classId(), "s1")).isEqualTo(clock.instant());
    }

    @Test void studentOnlySeesSelfAndCannotExportCompareOrReadOtherClass() throws Exception {
        fixture.mvc.perform(get(path()).with(fixture.as("s1", "STUDENT"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.scope").value("SELF")).andExpect(jsonPath("$.result.students.length()").value(1))
                .andExpect(jsonPath("$.result.students[0].studentId").value("s1")).andExpect(jsonPath("$.result.questions.length()").value(0));
        fixture.mvc.perform(get(path()).with(fixture.as("t2", "TEACHER"))).andExpect(status().isForbidden());
        fixture.mvc.perform(get(path() + "/export").with(fixture.as("s1", "STUDENT"))).andExpect(status().isForbidden());
        fixture.mvc.perform(get(path() + "/compare").param("otherClassId", fixture.b.classId()).with(fixture.as("s1", "STUDENT"))).andExpect(status().isForbidden());
        fixture.mvc.perform(get(path() + "/compare").param("otherClassId", fixture.b.classId()).with(fixture.as("t1", "TEACHER"))).andExpect(status().isOk());
        classes.leave(allocation.classId(), "s1"); fixture.mvc.perform(get(path()).with(fixture.as("s1", "STUDENT"))).andExpect(status().isForbidden());
    }

    @Test void pendingAndTeacherGradingDoNotResetInactiveOrAbandoned() throws Exception {
        configure(allocation, "LESSON:n1"); Instant old = clock.instant().minus(Duration.ofDays(8));
        var classroom = mongo.findById(allocation.classId(), Classroom.class);
        classroom.setStudents(classroom.getStudents().stream().map(s -> new Classroom.Student(s.userId(), s.displayName(), old, s.enrollmentId())).toList()); mongo.save(classroom);
        var scope = new LearningScope(allocation.classId(), allocation.allocationId(), allocation.versionId(), "assignment1");
        var submission = AssignmentSubmission.builder().assignmentId(scope.instanceId()).roadmapId("r1").scope(scope).studentId("s1")
                .studentName("One").submittedAt(Date.from(old)).status(ESubmissionStatus.PENDING).build(); mongo.insert(submission);
        var before = dashboard.report(allocation.classId(), "t1").students().getFirst(); assertThat(before.inactive()).isTrue();
        var pendingStats = dashboard.report(allocation.classId(), "t1").assessments().stream().filter(s -> s.kind().equals("ASSIGNMENT")).findFirst().get();
        assertThat(pendingStats.averageScore()).isNull(); assertThat(pendingStats.pendingStudents()).isEqualTo(1);
        assertThat(before.allocations().getFirst().nodes().getFirst().abandoned()).isTrue(); assertThat(before.averageQuizScore()).isNull();
        fixture.mvc.perform(put(fixture.learning(allocation) + "/assignments/assignment1/submissions/" + submission.getId() + "/grade")
                .with(fixture.as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content("{\"grade\":8}"))
                .andExpect(status().isOk());
        var after = dashboard.report(allocation.classId(), "t1").students().getFirst(); assertThat(after.inactive()).isTrue(); assertThat(after.lastActiveAt()).isEqualTo(old);
        var gradedStats = dashboard.report(allocation.classId(), "t1").assessments().stream().filter(s -> s.kind().equals("ASSIGNMENT")).findFirst().get();
        assertThat(gradedStats.averageScore()).isEqualTo(8); assertThat(gradedStats.scoredStudents()).isEqualTo(1);
    }

    @Test void questionErrorsUseActualSubmittedAnswersAndKeepVersionAndCounts() throws Exception {
        var first = fixture.postStudent(fixture.learning(allocation) + "/quizzes/q1/start", null);
        fixture.postStudent(fixture.learning(allocation) + "/quizzes/q1/attempts/" + first.get("attemptId").asText() + "/submit", Map.of("answers", List.of(Map.of("questionId", "question", "selectedOptionId", "wrong"))));
        var second = fixture.postStudent(fixture.learning(allocation) + "/quizzes/q1/start", null);
        fixture.postStudent(fixture.learning(allocation) + "/quizzes/q1/attempts/" + second.get("attemptId").asText() + "/submit", Map.of("answers", List.of(Map.of("questionId", "question", "selectedOptionId", "correct"))));
        var report = dashboard.report(allocation.classId(), "t1"); assertThat(report.averageQuizScore()).isEqualTo(100);
        assertThat(report.questions()).hasSize(1); assertThat(report.questions().getFirst().answeredCount()).isEqualTo(2);
        assertThat(report.questions().getFirst().incorrectCount()).isEqualTo(1); assertThat(report.questions().getFirst().versionId()).isEqualTo(allocation.versionId());
    }

    @Test void csvUsesSameNumbersAndNeutralizesFormulaNames() throws Exception {
        attempt(allocation, "s1", 80); var classroom = mongo.findById(allocation.classId(), Classroom.class);
        classroom.setStudents(classroom.getStudents().stream().map(s -> new Classroom.Student(s.userId(), s.userId().equals("s1") ? "=HYPERLINK(\"bad\")" : s.displayName(), s.joinedAt(), s.enrollmentId())).toList()); mongo.save(classroom);
        var csv = dashboard.csv(allocation.classId(), "t1");
        assertThat(csv).startsWith("\uFEFF").contains("progressDenominator", "\"80.0\"", "\"'=HYPERLINK(\"\"bad\"\")\"");
        fixture.mvc.perform(get(path() + "/export").with(fixture.as("t1", "TEACHER"))).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"));
        fixture.mvc.perform(get(path() + "/export").with(fixture.as("t2", "TEACHER"))).andExpect(status().isForbidden());
    }

    @Test void futureLearningUrlsStayPrivateBeforeStartDate() throws Exception {
        allocations.schedule(allocation.classId(), allocation.allocationId(), new AllocationDtos.ScheduleRequest(new AllocationDtos.Schedule(Instant.now().plusSeconds(3600), null, Map.of()), allocation.revision()), "t1");
        var student = dashboard.report(allocation.classId(), "s1"); assertThat(student.students().getFirst().allocations()).isEmpty();
        fixture.mvc.perform(get("/api/classes/" + allocation.classId() + "/legacy-allocations/" + allocation.allocationId() + "/study/" + allocation.versionId() + "/progress")
                .with(fixture.as("s1", "STUDENT"))).andExpect(status().isForbidden());
    }

    @Test void automaticExpiryDoesNotBecomeStudentActivity() {
        Instant old = clock.instant().minus(Duration.ofDays(8));
        var c = mongo.findById(allocation.classId(), Classroom.class); c.setStudents(c.getStudents().stream().map(s -> new Classroom.Student(s.userId(), s.displayName(), old, s.enrollmentId())).toList()); mongo.save(c);
        var expired = attempt(allocation, "s1", 0); expired.setStartedAt(LocalDateTime.ofInstant(old, ZoneId.systemDefault())); expired.setAutoSubmitted(true); mongo.save(expired);
        assertThat(dashboard.lastActivity(allocation.classId(), "s1")).isEqualTo(old);
        assertThat(dashboard.report(allocation.classId(), "t1").students().getFirst().inactive()).isTrue();
    }
}
