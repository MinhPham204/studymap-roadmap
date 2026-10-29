package com.techmap.classes;

import com.fasterxml.jackson.databind.*;
import com.mongodb.client.*;
import com.techmap.learning.entity.*;
import com.techmap.learning.enums.QuestionType;
import com.techmap.learning.mapper.QuizAttemptMapper;
import com.techmap.learning.mapper.AssignmentSubmissionMapper;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.service.impl.*;
import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.config.security.*;
import com.techmap.roadmap.messaging.*;
import com.techmap.shared.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.*;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import java.time.Instant;
import java.util.*;
import static com.techmap.classes.AllocationDtos.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringJUnitConfig(ClassAllocationApiIntegrationTest.Config.class)
@WebAppConfiguration
@EnabledIfEnvironmentVariable(named = "C1_TEST_MONGO_URI", matches = ".+")
class ClassAllocationApiIntegrationTest {
    @Configuration @EnableWebMvc
    @EnableMongoRepositories(basePackages = {"com.techmap.learning.repository", "com.techmap.roadmap.repository.impl"})
    @Import({PublishedVersionService.class, PublishedVersionController.class, ClassAllocationService.class,
            ClassAllocationController.class, AssignedRoadmapController.class, ClassService.class, ClassGroupService.class, ClassAnnouncementService.class,
            AllocationLearningAccess.class, AllocationLearningController.class, QuizAttemptServiceImpl.class,
            QuizAttemptMapper.class, FlashcardService.class, AssignmentSubmissionServiceImpl.class,
            com.techmap.learning.controller.StudentQuizAttemptController.class,
            com.techmap.learning.controller.FlashcardStudentController.class,
            com.techmap.learning.exception.GlobalExceptionHandler.class,
            SecurityConfig.class, JwtAuthenticationEntryPoint.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean(destroyMethod = "close") MongoClient client() { return MongoClients.create(System.getenv("C1_TEST_MONGO_URI")); }
        @Bean MongoTemplate mongoTemplate(MongoClient client) { return new MongoTemplate(client, "c2_test_allocation_" + UUID.randomUUID().toString().replace("-", "")); }
        @Bean NotificationStreamPublisher publisher() { return mock(NotificationStreamPublisher.class); }
        @Bean ClassRoadmapAllocationService currentAllocations() { return mock(ClassRoadmapAllocationService.class); }
        @Bean com.techmap.learning.service.LearningRedoRequirementService redoRequirements() { return mock(com.techmap.learning.service.LearningRedoRequirementService.class); }
        @Bean com.techmap.learning.service.RoadmapAssetMutationGuard assetMutationGuard() { return mock(com.techmap.learning.service.RoadmapAssetMutationGuard.class); }
        @Bean ObjectMapper mapper() { return new ObjectMapper().findAndRegisterModules(); }
        @Bean AssignmentSubmissionMapper assignmentMapper() { return org.mapstruct.factory.Mappers.getMapper(AssignmentSubmissionMapper.class); }
        @Bean com.techmap.roadmap.grpc.client.IStorageGrpcClient storage() { return mock(com.techmap.roadmap.grpc.client.IStorageGrpcClient.class); }
        @Bean com.techmap.roadmap.grpc.client.IProfileGrpcClient profile() { return mock(com.techmap.roadmap.grpc.client.IProfileGrpcClient.class); }
    }
    @Autowired WebApplicationContext context;
    @Autowired MongoTemplate mongo;
    @Autowired ClassService classes;
    @Autowired ClassGroupService groups;
    @Autowired FlashcardService flashcards;
    @Autowired PublishedVersionService versions;
    @Autowired ClassAllocationService allocations;
    @Autowired ObjectMapper mapper;
    @Autowired NotificationStreamPublisher publisher;
    MockMvc mvc;
    ClassDtos.ClassResponse a, b;
    VersionSummary version;
    Schedule schedule = new Schedule(Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-02T00:00:00Z"), Map.of());

    @BeforeEach void setup() {
        reset(publisher);
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
        a = classes.create(new ClassDtos.SaveRequest("Java A", null), "t1");
        b = classes.create(new ClassDtos.SaveRequest("Java B", null), "t1");
        for (var c : List.of(a, b)) { classes.join(c.joinCode(), "s1", "One"); classes.join(c.joinCode(), "s2", "Two"); }
        var r = RoadMap.builder().ownerId("t1").name("Java").nodes(List.of(Node.builder().nodeId("n1").label("Original").content("Old content").build())).build();
        r.setId("r1"); mongo.insert(r);
        var q = Quiz.builder().title("Quiz").roadmapId("r1").nodeId("n1").teacherId("t1").build(); q.setId("q1");
        var question = Question.builder().questionText("2+2?").questionType(QuestionType.MULTIPLE_CHOICE).orderIndex(0).build(); question.setId("question");
        var correct = Option.builder().optionText("4").isCorrect(true).orderIndex(0).build(); correct.setId("correct");
        var wrong = Option.builder().optionText("5").isCorrect(false).orderIndex(1).build(); wrong.setId("wrong");
        question.setOptions(List.of(correct, wrong)); q.setQuestions(List.of(question)); mongo.insert(q);
        var f = FlashcardSet.builder().title("Cards").teacherId("t1").roadmapId("r1").nodeId("n1")
                .cards(List.of(FlashcardSet.Card.builder().id("card").frontContent("Front").backContent("Back").orderIndex(0).build())).build();
        f.setId("f1"); mongo.insert(f);
        var assignment = Assignment.builder().title("Homework").teacherId("t1").roadmapId("r1").description("Explain Java").build();
        assignment.setId("assignment1"); mongo.insert(assignment);
        version = versions.publish("r1", new PublishRequest(List.of("q1"), List.of("f1"), List.of("assignment1"), true), "t1");
    }

    @AfterEach void cleanup() {
        assertThat(mongo.getDb().getName()).startsWith("c2_test_allocation_"); mongo.getDb().drop();
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor as(String id, String role) {
        return jwt().jwt(j -> j.subject(id).claim("name", id)).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
    private String path(ClassDtos.ClassResponse c) { return "/api/classes/" + c.classId() + "/legacy-allocations"; }
    AllocationResponse allocate(ClassDtos.ClassResponse c) {
        return allocations.create(c.classId(), new CreateRequest("r1", version.versionId(), null,
                List.of("QUIZ:q1", "FLASHCARD:f1", "ASSIGNMENT:assignment1"), "Học nội dung được giao", schedule), "t1");
    }
    String learning(AllocationResponse x) { return path(x.classId().equals(a.classId()) ? a : b) + "/" + x.allocationId() + "/learning/" + x.versionId(); }
    JsonNode postStudent(String path, Object body) throws Exception {
        var request = post(path).with(as("s1", "STUDENT"));
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body));
        return mapper.readTree(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("result");
    }

    @Test void assignedRoadmapsFollowCurrentClassAndGroupAccess() throws Exception {
        var first = allocate(a); var second = allocate(b);
        var group = groups.create(a.classId(), new ClassGroupDtos.SaveGroupRequest("Group", List.of("s2")), "t1");
        allocations.create(a.classId(), new CreateRequest("r1", version.versionId(), group.groupId(),
                List.of("QUIZ:q1"), "Learn", schedule), "t1");
        var assigned = allocations.assignedRoadmaps("s1");
        assertThat(assigned).extracting(AssignedRoadmap::allocationId).containsExactlyInAnyOrder(first.allocationId(), second.allocationId());
        assertThat(assigned).extracting(AssignedRoadmap::className).containsExactlyInAnyOrder("Java A", "Java B");
        mvc.perform(get("/api/assigned-roadmaps").with(as("s1", "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.length()").value(2));
        mvc.perform(get("/api/assigned-roadmaps")).andExpect(status().isUnauthorized());
        classes.leave(a.classId(), "s1");
        assertThat(allocations.assignedRoadmaps("s1")).extracting(AssignedRoadmap::allocationId).containsExactly(second.allocationId());
    }

    @Test void assignedFlashcardsUseTheExistingStudentTabAndSessionApi() throws Exception {
        var first = allocate(a); var second = allocate(b);
        var sets = flashcards.getAvailableSets("s1");
        assertThat(sets).hasSize(2);
        assertThat(sets).extracting(s -> s.getScope().allocationId()).containsExactlyInAnyOrder(first.allocationId(), second.allocationId());
        assertThat(sets).extracting(s -> s.getClassName()).containsExactlyInAnyOrder("Java A", "Java B");
        mvc.perform(get("/api/v1/student/flashcards/sets").with(as("s1", "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.length()").value(2));
        var started = postStudent(learning(first) + "/flashcards/f1/start", null);
        String sessionPath = "/api/v1/student/flashcards/sessions/" + started.get("id").asText();
        mvc.perform(get(sessionPath).with(as("s1", "STUDENT"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.scope.allocationId").value(first.allocationId()));
        mvc.perform(post(sessionPath + "/complete").with(as("s1", "STUDENT"))).andExpect(status().isBadRequest());
        mvc.perform(put(sessionPath + "/cards/card").with(as("s1", "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":\"REMEMBERED\",\"currentIndex\":0}"))
                .andExpect(status().isOk());
        mvc.perform(post(sessionPath + "/complete").with(as("s1", "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.status").value("COMPLETED"));
        assertThat(flashcards.getAvailableSets("s1").stream().filter(s -> s.getScope().allocationId().equals(second.allocationId())).findFirst().orElseThrow()
                .getProgress().isCompleted()).isFalse();
        classes.leave(a.classId(), "s1");
        mvc.perform(get(sessionPath).with(as("s1", "STUDENT"))).andExpect(status().isForbidden());
        assertThat(flashcards.getAvailableSets("s1")).hasSize(1);
    }

    @Test void flashcardTabExcludesFutureAndUnauthorizedGroupAllocations() {
        var group = groups.create(a.classId(), new ClassGroupDtos.SaveGroupRequest("Group", List.of("s2")), "t1");
        allocations.create(a.classId(), new CreateRequest("r1", version.versionId(), group.groupId(),
                List.of("FLASHCARD:f1"), "Cards", schedule), "t1");
        var future = new Schedule(Instant.now().plusSeconds(3600), null, Map.of());
        allocations.create(b.classId(), new CreateRequest("r1", version.versionId(), null,
                List.of("FLASHCARD:f1"), "Cards", future), "t1");
        assertThat(flashcards.getAvailableSets("s1")).isEmpty();
        assertThat(flashcards.getAvailableSets("s2")).hasSize(1);
    }

    @Test void publicationIsDetachedAndDoesNotAutoSwitch() {
        var x = allocate(a); var y = allocate(b);
        var draft = mongo.findById("r1", RoadMap.class); draft.getNodes().getFirst().setContent("New content"); mongo.save(draft);
        var quiz = mongo.findById("q1", Quiz.class); quiz.getQuestions().getFirst().setQuestionText("Edited"); mongo.save(quiz);
        var next = versions.publish("r1", new PublishRequest(List.of("q1"), List.of(), List.of(), true), "t1");
        assertThat(allocations.detail(a.classId(), x.allocationId(), "s1").versionId()).isEqualTo(version.versionId());
        assertThat(versions.require(version.versionId()).getQuizzes().getFirst().getQuestions().getFirst().getQuestionText()).isEqualTo("2+2?");
        var switched = allocations.switchVersion(a.classId(), x.allocationId(), new SwitchRequest(next.versionId(), List.of("QUIZ:q1"), x.revision()), "t1");
        assertThat(switched.nodes().getFirst().getContent()).isEqualTo("New content");
        assertThat(allocations.detail(b.classId(), y.allocationId(), "s1").nodes().getFirst().getContent()).isEqualTo("Old content");
    }

    @Test void invalidSourcesVersionsAndUnapprovedPublicationAreRejected() throws Exception {
        mvc.perform(post("/api/publications/r1/versions").with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(new PublishRequest(List.of("q1"), List.of(), List.of(), false)))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/publications/r1/versions").with(as("t2", "TEACHER")).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(new PublishRequest(List.of(), List.of(), List.of(), true)))).andExpect(status().isForbidden());
        var wrong = new CreateRequest("r1", "draft-id", null, List.of(), "Learn", schedule);
        mvc.perform(post(path(a)).with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(wrong)))
                .andExpect(status().isNotFound());
        assertThatThrownBy(() -> allocations.create(a.classId(), new CreateRequest("r1", version.versionId(), null, List.of("QUIZ:foreign"), "Learn", schedule), "t1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        var foreign = mongo.findById("q1", Quiz.class); foreign.setRoadmapId("other"); mongo.save(foreign);
        assertThatThrownBy(() -> versions.publish("r1", new PublishRequest(List.of("q1"), List.of(), List.of(), true), "t1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
    }

    @Test void ownershipRoleAndCrossClassIdSubstitutionAreEnforced() throws Exception {
        var x = allocate(a);
        mvc.perform(get(path(a))).andExpect(status().isUnauthorized());
        mvc.perform(get(path(a)).with(as("t2", "TEACHER"))).andExpect(status().isForbidden());
        mvc.perform(get(path(a)).with(as("outsider", "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(get(path(b) + "/" + x.allocationId()).with(as("s1", "STUDENT"))).andExpect(status().isNotFound());
        mvc.perform(put(path(a) + "/" + x.allocationId() + "/schedule").with(as("s1", "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(new ScheduleRequest(schedule, x.revision()))))
                .andExpect(status().isForbidden());
    }

    @Test void schedulesPersistRemoveOverridesAndRejectInvalidOrStaleEdits() throws Exception {
        var x = allocate(a); var y = allocate(b);
        var override = new Schedule(schedule.startsAt(), null, Map.of("n1", Instant.parse("2026-01-03T00:00:00Z")));
        var changed = allocations.schedule(a.classId(), x.allocationId(), new ScheduleRequest(override, x.revision()), "t1");
        assertThat(allocations.detail(a.classId(), x.allocationId(), "s1").schedule()).isEqualTo(override);
        assertThat(allocations.detail(b.classId(), y.allocationId(), "s1").schedule()).isEqualTo(schedule);
        mvc.perform(put(path(a) + "/" + x.allocationId() + "/schedule").with(as("t1", "TEACHER"))
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(new ScheduleRequest(schedule, x.revision())))).andExpect(status().isConflict());
        var removed = allocations.schedule(a.classId(), x.allocationId(), new ScheduleRequest(schedule, changed.revision()), "t1");
        assertThat(removed.schedule().nodeDeadlines()).isEmpty();
        var invalid = new Schedule(schedule.startsAt(), schedule.startsAt().minusSeconds(1), Map.of());
        assertThatThrownBy(() -> allocations.schedule(a.classId(), x.allocationId(), new ScheduleRequest(invalid, removed.revision()), "t1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThat(allocations.detail(a.classId(), x.allocationId(), "s1").schedule()).isEqualTo(schedule);
    }

    @Test void sameLearnerQuizAttemptsAreIndependentAndLateAccepted() throws Exception {
        var x = allocate(a); var y = allocate(b);
        var ax = postStudent(learning(x) + "/quizzes/q1/start", null);
        var by = postStudent(learning(y) + "/quizzes/q1/start", null);
        assertThat(ax.get("attemptId").asText()).isNotEqualTo(by.get("attemptId").asText());
        assertThat(ax.toString()).doesNotContain("correctAnswer", "isCorrect", "explanation");
        var result = postStudent(learning(x) + "/quizzes/q1/attempts/" + ax.get("attemptId").asText() + "/submit",
                Map.of("answers", List.of(Map.of("questionId", "question", "selectedOptionId", "correct"))));
        assertThat(result.get("score").asDouble()).isEqualTo(100);
        assertThat(result.get("late").asBoolean()).isTrue();
        assertThat(result.get("scope").get("classId").asText()).isEqualTo(a.classId());
        mvc.perform(get(learning(x) + "/quizzes/q1/attempts").with(as("s1", "STUDENT")))
                .andExpect(jsonPath("$.result[0].late").value(true));
        var bx = mongo.findById(by.get("attemptId").asText(), QuizAttempt.class);
        assertThat(bx.getSubmittedAt()).isNull();
        assertThat(bx.getScore()).isNull();
    }

    @Test void startDateAndRevocationApplyToExistingAttemptsAndGroups() throws Exception {
        var group = groups.create(a.classId(), new ClassGroupDtos.SaveGroupRequest("G", List.of("s1")), "t1");
        var x = allocations.create(a.classId(), new CreateRequest("r1", version.versionId(), group.groupId(), List.of("QUIZ:q1"), "Learn", schedule), "t1");
        var attempt = postStudent(learning(x) + "/quizzes/q1/start", null).get("attemptId").asText();
        groups.edit(a.classId(), group.groupId(), new ClassGroupDtos.SaveGroupRequest("G", List.of("s2")), "t1");
        mvc.perform(get(learning(x) + "/quizzes/q1/attempts/" + attempt).with(as("s1", "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/quiz-attempts/" + attempt + "/status").with(as("s1", "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/quiz-attempts/active").param("quizId", x.allocationId() + ":" + x.versionId() + ":q1")
                .with(as("s1", "STUDENT"))).andExpect(status().isForbidden());
        groups.edit(a.classId(), group.groupId(), new ClassGroupDtos.SaveGroupRequest("G", List.of("s1")), "t1");
        classes.leave(a.classId(), "s1"); classes.join(a.joinCode(), "s1", "One");
        mvc.perform(post(learning(x) + "/quizzes/q1/start").with(as("s1", "STUDENT"))).andExpect(status().isForbidden());
        var future = new Schedule(Instant.now().plusSeconds(3600), null, Map.of());
        var y = allocations.create(b.classId(), new CreateRequest("r1", version.versionId(), null, List.of("QUIZ:q1"), "Learn", future), "t1");
        mvc.perform(post(learning(y) + "/quizzes/q1/start").with(as("s1", "STUDENT"))).andExpect(status().isForbidden());
        assertThat(allocations.detail(b.classId(), y.allocationId(), "s1").nodes()).isEmpty();
    }

    @Test void explicitSwitchPreservesOldEvidenceAndBlocksOldVersionWrites() throws Exception {
        var x = allocate(a);
        var attempt = postStudent(learning(x) + "/quizzes/q1/start", null).get("attemptId").asText();
        var next = versions.publish("r1", new PublishRequest(List.of("q1"), List.of(), List.of(), true), "t1");
        allocations.switchVersion(a.classId(), x.allocationId(), new SwitchRequest(next.versionId(), List.of("QUIZ:q1"), x.revision()), "t1");
        mvc.perform(post(learning(x) + "/quizzes/q1/attempts/" + attempt + "/submit").with(as("s1", "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"answers\":[{\"questionId\":\"question\",\"selectedOptionId\":\"correct\"}]}"))
                .andExpect(status().isForbidden());
        assertThat(mongo.findById(attempt, QuizAttempt.class).getQuiz().getScope().versionId()).isEqualTo(version.versionId());
        mvc.perform(get(learning(x) + "/quizzes/q1/attempts/" + attempt).with(as("s1", "STUDENT"))).andExpect(status().isOk());
    }

    @Test void assignmentsAndFlashcardsStayIndependentAcrossClasses() throws Exception {
        var x = allocate(a); var y = allocate(b);
        var sx = postStudent(learning(x) + "/assignments/assignment1/submit", Map.of("textContent", "Class A", "fileIds", List.of()));
        var sy = postStudent(learning(y) + "/assignments/assignment1/submit", Map.of("textContent", "Class B", "fileIds", List.of()));
        assertThat(sx.get("id").asText()).isNotEqualTo(sy.get("id").asText());
        assertThat(sx.get("late").asBoolean()).isTrue();
        assertThat(mongo.findById(sx.get("id").asText(), AssignmentSubmission.class).getTextContent()).isEqualTo("Class A");
        var fx = postStudent(learning(x) + "/flashcards/f1/start", null);
        var fy = postStudent(learning(y) + "/flashcards/f1/start", null);
        assertThat(fx.get("id").asText()).isNotEqualTo(fy.get("id").asText());
        mvc.perform(put(learning(x) + "/flashcards/f1/sessions/" + fx.get("id").asText() + "/cards/card").with(as("s1", "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":\"REMEMBERED\",\"currentIndex\":0}")).andExpect(status().isOk());
        var completed = postStudent(learning(x) + "/flashcards/f1/sessions/" + fx.get("id").asText() + "/complete", null);
        assertThat(completed.get("late").asBoolean()).isTrue();
        assertThat(mongo.findById(fy.get("id").asText(), FlashcardStudySession.class).getCompletedAt()).isNull();
    }

    @Test void notificationFailurePreservesAllocationAndRetryChecksCurrentEnrollment() {
        doThrow(new IllegalStateException("test transport unavailable")).when(publisher).publish(any());
        var x = allocate(a);
        assertThat(mongo.findById(x.allocationId(), ClassAllocation.class)).isNotNull();
        classes.leave(a.classId(), "s1"); classes.join(a.joinCode(), "s1", "One");
        reset(publisher); allocations.retryNotifications(a.classId(), x.allocationId(), "t1");
        var events = org.mockito.ArgumentCaptor.forClass(NotificationEventMessage.class);
        verify(publisher, times(1)).publish(events.capture());
        assertThat(events.getValue().getReceiverUserId()).isEqualTo("s2");
        assertThat(events.getValue().getReferenceType()).isEqualTo("CLASS_ALLOCATION");
        assertThat(events.getValue().getReferenceId()).isEqualTo(a.classId() + ":" + x.allocationId());
        allocations.retryNotifications(a.classId(), x.allocationId(), "t1"); verifyNoMoreInteractions(publisher);
    }

    @Test void realVersionMismatchAndGroupScheduleVersionRecipientsAreChecked() {
        var other = RoadMap.builder().ownerId("t1").name("Other").build(); other.setId("r2"); mongo.insert(other);
        var otherVersion = versions.publish("r2", new PublishRequest(List.of(), List.of(), List.of(), true), "t1");
        assertThatThrownBy(() -> allocations.create(a.classId(), new CreateRequest("r1", otherVersion.versionId(), null, List.of(), "Learn", schedule), "t1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        var group = groups.create(a.classId(), new ClassGroupDtos.SaveGroupRequest("G", List.of("s1")), "t1");
        var x = allocations.create(a.classId(), new CreateRequest("r1", version.versionId(), group.groupId(), List.of("QUIZ:q1"), "Learn", schedule), "t1");
        var next = versions.publish("r1", new PublishRequest(List.of("q1"), List.of(), List.of(), true), "t1");
        reset(publisher);
        var changed = allocations.schedule(a.classId(), x.allocationId(), new ScheduleRequest(new Schedule(schedule.startsAt(), null, Map.of()), x.revision()), "t1");
        allocations.switchVersion(a.classId(), x.allocationId(), new SwitchRequest(next.versionId(), List.of("QUIZ:q1"), changed.revision()), "t1");
        var events = org.mockito.ArgumentCaptor.forClass(NotificationEventMessage.class);
        verify(publisher, times(2)).publish(events.capture());
        assertThat(events.getAllValues()).allSatisfy(e -> {
            assertThat(e.getReceiverUserId()).isEqualTo("s1");
            assertThat(e.getReferenceType()).isEqualTo("CLASS_ALLOCATION");
        });
        assertThat(events.getAllValues()).extracting(e -> e.getMetadata().get("eventId")).doesNotHaveDuplicates();
    }

    @Test void classTeacherGradesOnlyTheirScopedSubmission() throws Exception {
        var x = allocate(a); var y = allocate(b);
        var sx = postStudent(learning(x) + "/assignments/assignment1/submit", Map.of("textContent", "Class A", "fileIds", List.of()));
        var sy = postStudent(learning(y) + "/assignments/assignment1/submit", Map.of("textContent", "Class B", "fileIds", List.of()));
        String url = learning(x) + "/assignments/assignment1/submissions/" + sx.get("id").asText() + "/grade";
        mvc.perform(put(url).with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content("{\"grade\":8,\"feedback\":\"Reviewed\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.status").value("GRADED")).andExpect(jsonPath("$.result.grade").value(8));
        mvc.perform(put(url).with(as("t2", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content("{\"grade\":9}"))
                .andExpect(status().isForbidden());
        mvc.perform(put(learning(x) + "/assignments/assignment1/submissions/" + sy.get("id").asText() + "/grade")
                .with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content("{\"grade\":9}"))
                .andExpect(status().isNotFound());
        assertThat(mongo.findById(sy.get("id").asText(), AssignmentSubmission.class).getGrade()).isNull();
    }
}
