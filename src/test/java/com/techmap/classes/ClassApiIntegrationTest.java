package com.techmap.classes;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.roadmap.config.security.JwtAuthenticationEntryPoint;
import com.techmap.roadmap.config.security.SecurityConfig;
import com.techmap.shared.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringJUnitConfig(ClassApiIntegrationTest.Config.class)
@WebAppConfiguration
@EnabledIfEnvironmentVariable(named = "C1_TEST_MONGO_URI", matches = ".+")
class ClassApiIntegrationTest {
    private static final java.util.concurrent.atomic.AtomicInteger MONGO_FIND_COMMANDS =
            new java.util.concurrent.atomic.AtomicInteger();

    @Configuration
    @EnableWebMvc
    @Import({ClassController.class, ClassService.class, ClassRoadmapAllocationController.class, ClassesDashboardController.class,
            ClassesDashboardService.class, ClassesProgressService.class,
            ClassLearningProgressService.class, SecurityConfig.class,
            JwtAuthenticationEntryPoint.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean(destroyMethod = "close") MongoClient mongoClient() {
            var settings = com.mongodb.MongoClientSettings.builder()
                    .applyConnectionString(new com.mongodb.ConnectionString(System.getenv("C1_TEST_MONGO_URI")))
                    .addCommandListener(new com.mongodb.event.CommandListener() {
                        @Override public void commandStarted(com.mongodb.event.CommandStartedEvent event) {
                            if ("find".equals(event.getCommandName())) MONGO_FIND_COMMANDS.incrementAndGet();
                        }
                        @Override public void commandSucceeded(com.mongodb.event.CommandSucceededEvent event) {}
                        @Override public void commandFailed(com.mongodb.event.CommandFailedEvent event) {}
                    }).build();
            return MongoClients.create(settings);
        }
        @Bean MongoTemplate mongoTemplate(MongoClient client) {
            return new MongoTemplate(client, "c1_test_api_" + UUID.randomUUID().toString().replace("-", ""));
        }
        @Bean com.techmap.roadmap.grpc.client.IProfileGrpcClient profileClient() {
            return org.mockito.Mockito.mock(com.techmap.roadmap.grpc.client.IProfileGrpcClient.class);
        }
        @Bean StudentClassLeaderboardService studentLeaderboard() {
            return org.mockito.Mockito.mock(StudentClassLeaderboardService.class);
        }
        @Bean ClassRoadmapAllocationService allocations(MongoTemplate mongo, com.techmap.roadmap.service.impl.RoadmapVersionService versions) {
            return new ClassRoadmapAllocationService(mongo, org.mockito.Mockito.mock(com.techmap.roadmap.repository.impl.RoadMapRepository.class), versions);
        }
        @Bean com.techmap.roadmap.service.impl.RoadmapVersionService versions() {
            return org.mockito.Mockito.mock(com.techmap.roadmap.service.impl.RoadmapVersionService.class);
        }
        @Bean com.fasterxml.jackson.databind.ObjectMapper objectMapper() {
            return new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired MongoTemplate mongo;
    @Autowired com.techmap.roadmap.service.impl.RoadmapVersionService versions;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper mapper;

    @AfterEach void cleanup() { mongo.getDb().drop(); }

    private org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor as(String id, String role) {
        return jwt().jwt(j -> j.subject(id).claim("name", id))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Test void recentContentUsesTheClassMembershipAtReadTime() throws Exception {
        var mvc = webAppContextSetup(context).apply(springSecurity()).build();
        var created = mvc.perform(post("/api/classes").with(as("teacher", "TEACHER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Java A\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var classroom = mapper.readTree(created).get("result");
        String classId = classroom.get("classId").asText();
        mvc.perform(post("/api/classes/join").with(as("student", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(new ClassDtos.JoinRequest(classroom.get("joinCode").asText()))))
                .andExpect(status().isOk());
        mongo.insert(com.techmap.roadmap.entity.RoadmapPublishedCurrent.builder()
                .roadmapId("roadmap").name("Published Java").build());
        mongo.insert(ClassRoadmapAllocation.builder().id("allocation").classId(classId)
                .roadmapId("roadmap").createdAt(java.time.Instant.now()).build());

        String recent = "/api/classes/dashboard/recent-content";
        mvc.perform(get(recent).with(as("student", "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result[0].allocationId").value("allocation"))
                .andExpect(jsonPath("$.result[0].title").value("Published Java"));
        mvc.perform(get(recent).with(as("outsider", "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.length()").value(0));
        mvc.perform(delete("/api/classes/" + classId + "/students/student").with(as("teacher", "TEACHER")))
                .andExpect(status().isOk());
        mvc.perform(get(recent).with(as("student", "STUDENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.length()").value(0));
    }

    @Test void upcomingSeparatesSharedAssignmentPositionsAndRechecksClassMembership() throws Exception {
        var mvc = webAppContextSetup(context).apply(springSecurity()).build();
        String classA = createAndJoin(mvc, "Java A");
        String classB = createAndJoin(mvc, "Java B");
        var early = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).plusSeconds(3600);
        var late = early.plusSeconds(3600);
        var assignment = com.techmap.learning.entity.Assignment.builder().title("Shared assignment").build();
        assignment.setId("shared");
        mongo.insert(assignment);

        var attachments = java.util.List.of("one", "two").stream().map(id ->
                com.techmap.roadmap.entity.RoadmapActivityAttachment.builder().logicalActivityId(id)
                        .nodeId("topic-" + id).assetId("shared")
                        .assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.ASSIGNMENT).build()).toList();
        org.mockito.Mockito.when(versions.getCurrent("shared-roadmap")).thenReturn(
                com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                        .roadmapId("shared-roadmap").attachments(attachments).build());
        mongo.insert(ClassRoadmapAllocation.builder().id("allocation-a").classId(classA).roadmapId("shared-roadmap")
                .deadlineAt(early).build());
        mongo.insert(ClassRoadmapAllocation.builder().id("allocation-b").classId(classB).roadmapId("shared-roadmap")
                .deadlineAt(late).build());
        mongo.insert(ClassRoadmapAllocation.builder().id("future").classId(classA).roadmapId("shared-roadmap")
                .startAt(early).deadlineAt(late).build());
        mongo.insert(com.techmap.learning.entity.AssignmentSubmission.builder().assignmentId("shared").studentId("learner")
                .allocationId("allocation-a").logicalActivityId("one").submittedAt(new java.util.Date()).build());

        String upcoming = "/api/classes/dashboard/upcoming";
        var response = mvc.perform(get(upcoming).with(as("learner", "STUDENT"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.items.length()").value(3))
                .andExpect(jsonPath("$.result.items[0].allocationId").value("allocation-a"))
                .andExpect(jsonPath("$.result.items[0].logicalActivityId").value("two"))
                .andExpect(jsonPath("$.result.items[1].allocationId").value("allocation-b"))
                .andExpect(jsonPath("$.result.items[1].logicalActivityId").value("one"))
                .andReturn().getResponse().getContentAsString();
        var items = mapper.readTree(response).get("result").get("items");
        org.assertj.core.api.Assertions.assertThat(mapper.treeToValue(items.get(0).get("dueAt"), java.time.Instant.class)).isEqualTo(early);
        org.assertj.core.api.Assertions.assertThat(mapper.treeToValue(items.get(1).get("dueAt"), java.time.Instant.class)).isEqualTo(late);
        mvc.perform(get(upcoming).with(as("outsider", "STUDENT")))
                .andExpect(jsonPath("$.result.items.length()").value(0));
        mvc.perform(get(upcoming).with(as("teacher", "TEACHER"))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/classes/" + classA + "/students/learner").with(as("teacher", "TEACHER")))
                .andExpect(status().isOk());
        mvc.perform(get(upcoming).with(as("learner", "STUDENT")))
                .andExpect(jsonPath("$.result.items.length()").value(2))
                .andExpect(jsonPath("$.result.items[0].allocationId").value("allocation-b"));
    }

    @Test void progressUsesPersistedEvidenceAndReturnsOnlyCurrentMembership() throws Exception {
        var mvc = webAppContextSetup(context).apply(springSecurity()).build();
        String classId = createAndJoin(mvc, "Progress class");
        String secondClass = createAndJoin(mvc, "Other progress class");
        var topic = com.techmap.roadmap.entity.Node.builder().nodeId("topic")
                .nodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE).build();
        org.mockito.Mockito.when(versions.getCurrent("progress-roadmap")).thenReturn(
                com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder().nodes(java.util.List.of(topic)).build());
        mongo.insert(ClassRoadmapAllocation.builder().id("progress-allocation").classId(classId).roadmapId("progress-roadmap").build());
        mongo.insert(ClassRoadmapAllocation.builder().id("other-progress-allocation").classId(secondClass).roadmapId("progress-roadmap").build());
        mongo.insert(com.techmap.roadmap.entity.NodeProgressTracking.builder().userId("learner").roadmapId("progress-roadmap")
                .allocationId("progress-allocation").nodeId("topic").trackingStatus(com.techmap.roadmap.enums.ENodeStatus.DONE).build());
        String endpoint = "/api/classes/dashboard/progress";
        var response = mvc.perform(get(endpoint).with(as("learner", "STUDENT"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var result = mapper.readTree(response).get("result");
        org.assertj.core.api.Assertions.assertThat(result.get(classId).get("completed").asLong()).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(result.get(classId).get("total").asLong()).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(result.get(secondClass).get("completed").asLong()).isZero();
        org.assertj.core.api.Assertions.assertThat(result.get(classId).get("scope").asText()).isEqualTo("PERSONAL");
        var teacher = mvc.perform(get(endpoint).with(as("teacher", "TEACHER"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(mapper.readTree(teacher).get("result").get(classId).get("scope").asText()).isEqualTo("CLASS");
        mvc.perform(get(endpoint).with(as("outsider", "STUDENT")))
                .andExpect(jsonPath("$.result").isEmpty());
        mvc.perform(delete("/api/classes/" + classId + "/students/learner").with(as("teacher", "TEACHER")))
                .andExpect(status().isOk());
        var revoked = mvc.perform(get(endpoint).with(as("learner", "STUDENT"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(mapper.readTree(revoked).get("result").has(classId)).isFalse();
    }

    @Test void learningProgressUsesMongoEvidenceGroupAudienceAndReadOnlyTeacherAuthorization() throws Exception {
        var mvc = webAppContextSetup(context).apply(springSecurity()).build();
        String classId = createAndJoin(mvc, "Learning progress integration");
        String secondClassId = createAndJoin(mvc, "Other learning progress class");
        String joinCode = mongo.findById(classId, Classroom.class).getJoinCode();
        for (String studentId : new String[] {"second-learner", "outside-group"}) {
            mvc.perform(post("/api/classes/join").with(as(studentId, "STUDENT"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(new ClassDtos.JoinRequest(joinCode))))
                    .andExpect(status().isOk());
        }

        Classroom classroom = mongo.findById(classId, Classroom.class);
        var group = new ClassGroup();
        group.setId("learning-progress-group");
        group.setClassId(classId);
        group.setName("Eligible learners");
        group.setMembers(classroom.getStudents().stream()
                .filter(student -> !"outside-group".equals(student.userId())).toList());
        mongo.insert(group);

        mongo.insert(ClassRoadmapAllocation.builder().id("learning-progress-allocation").classId(classId)
                .groupId(group.getId()).roadmapId("learning-progress-roadmap").roadmapVersionId("published-v1").build());
        mongo.insert(ClassRoadmapAllocation.builder().id("other-class-allocation").classId(secondClassId)
                .roadmapId("learning-progress-roadmap").roadmapVersionId("published-v1").build());

        var topicNodes = java.util.stream.IntStream.rangeClosed(1, 5).mapToObj(index ->
                com.techmap.roadmap.entity.Node.builder().nodeId("topic-" + index).label("Topic " + index)
                        .nodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE).build()).toList();
        var decorative = com.techmap.roadmap.entity.Node.builder().nodeId("decoration").label("Decoration")
                .nodeType(com.techmap.roadmap.enums.ENodeType.NO_TOPIC_NODE).build();
        org.mockito.Mockito.when(versions.getCurrent("learning-progress-roadmap")).thenReturn(
                com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                        .name("Published plan").nodes(java.util.stream.Stream.concat(topicNodes.stream(), java.util.stream.Stream.of(decorative)).toList())
                        .build());

        String eligibleStudent = "learner";
        for (int index = 1; index <= 3; index++) {
            mongo.insert(com.techmap.roadmap.entity.NodeProgressTracking.builder().userId(eligibleStudent)
                    .roadmapId("learning-progress-roadmap").roadmapVersionId("published-v1")
                    .allocationId("learning-progress-allocation").nodeId("topic-" + index)
                    .trackingStatus(com.techmap.roadmap.enums.ENodeStatus.DONE).build());
        }
        mongo.insert(com.techmap.roadmap.entity.NodeProgressTracking.builder().userId("second-learner")
                .roadmapId("learning-progress-roadmap").roadmapVersionId("published-v1")
                .allocationId("learning-progress-allocation").nodeId("topic-4")
                .trackingStatus(com.techmap.roadmap.enums.ENodeStatus.IN_PROGRESS).build());
        mongo.insert(com.techmap.roadmap.entity.NodeProgressTracking.builder().userId("outside-group")
                .roadmapId("learning-progress-roadmap").roadmapVersionId("published-v1")
                .allocationId("learning-progress-allocation").nodeId("topic-1")
                .trackingStatus(com.techmap.roadmap.enums.ENodeStatus.DONE).build());
        mongo.insert(com.techmap.roadmap.entity.NodeProgressTracking.builder().userId(eligibleStudent)
                .roadmapId("learning-progress-roadmap").roadmapVersionId("old-version")
                .allocationId("learning-progress-allocation").nodeId("topic-4")
                .trackingStatus(com.techmap.roadmap.enums.ENodeStatus.DONE).build());
        mongo.insert(com.techmap.roadmap.entity.NodeProgressTracking.builder().userId(eligibleStudent)
                .roadmapId("learning-progress-roadmap").roadmapVersionId("published-v1")
                .allocationId("other-class-allocation").nodeId("topic-5")
                .trackingStatus(com.techmap.roadmap.enums.ENodeStatus.DONE).build());

        long progressCountBeforeRead = mongo.count(new org.springframework.data.mongodb.core.query.Query(),
                com.techmap.roadmap.entity.NodeProgressTracking.class);
        String endpoint = "/api/classes/" + classId + "/learning-progress";
        mvc.perform(get(endpoint).param("allocationId", "learning-progress-allocation")
                        .with(as("teacher", "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.classProgress.completed").value(3))
                .andExpect(jsonPath("$.result.classProgress.total").value(10))
                .andExpect(jsonPath("$.result.allocation.eligibleStudents").value(2))
                .andExpect(jsonPath("$.result.allocation.progress.completed").value(3))
                .andExpect(jsonPath("$.result.allocation.progress.total").value(10))
                .andExpect(jsonPath("$.result.allocation.nodes.length()").value(5))
                .andExpect(jsonPath("$.result.allocation.nodes[0].completed").value(1))
                .andExpect(jsonPath("$.result.allocation.nodes[1].completed").value(1))
                .andExpect(jsonPath("$.result.allocation.nodes[2].completed").value(1))
                .andExpect(jsonPath("$.result.allocation.nodes[3].completed").value(0))
                .andExpect(jsonPath("$.result.allocation.nodes[4].completed").value(0))
                .andExpect(jsonPath("$.result.allocation.students.length()").value(2))
                .andExpect(jsonPath("$.result.allocation.students[0].studentId").value("learner"))
                .andExpect(jsonPath("$.result.allocation.students[0].progressPercent").value(60))
                .andExpect(jsonPath("$.result.allocation.students[0].cells.length()").value(5))
                .andExpect(jsonPath("$.result.allocation.students[0].cells[0].learningStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.result.allocation.students[1].studentId").value("second-learner"))
                .andExpect(jsonPath("$.result.allocation.students[1].progressPercent").value(0))
                .andExpect(jsonPath("$.result.allocation.students[1].learningStatus").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.result.allocation.students[1].cells[3].learningStatus").value("IN_PROGRESS"));

        mvc.perform(get("/api/classes/" + classId + "/allocations/learning-progress-allocation/learning-progress")
                        .with(as(eligibleStudent, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.nodes.length()").value(5))
                .andExpect(jsonPath("$.result.nodes[0].status").value("DONE"))
                .andExpect(jsonPath("$.result.nodes[1].status").value("DONE"))
                .andExpect(jsonPath("$.result.nodes[2].status").value("DONE"))
                .andExpect(jsonPath("$.result.nodes[3].status").value("PENDING"))
                .andExpect(jsonPath("$.result.nodes[4].status").value("PENDING"));
        mvc.perform(get("/api/classes/" + classId + "/students/" + eligibleStudent + "/learning")
                        .param("allocationId", "learning-progress-allocation").with(as("teacher", "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.roadmaps[0].completed").value(3))
                .andExpect(jsonPath("$.result.roadmaps[0].total").value(5));
        mvc.perform(get("/api/classes/dashboard/progress").with(as("learner", "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result['" + classId + "'].completed").value(3))
                .andExpect(jsonPath("$.result['" + classId + "'].total").value(5));
        mvc.perform(get("/api/classes/" + classId + "/dashboard").with(as("teacher", "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.progress.completed").value(3))
                .andExpect(jsonPath("$.result.progress.total").value(10));
        org.assertj.core.api.Assertions.assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(),
                com.techmap.roadmap.entity.NodeProgressTracking.class)).isEqualTo(progressCountBeforeRead);
        mvc.perform(get(endpoint).param("allocationId", "other-class-allocation")
                        .with(as("teacher", "TEACHER")))
                .andExpect(status().isForbidden());
        mvc.perform(get(endpoint).param("allocationId", "learning-progress-allocation")
                        .with(as("other-teacher", "TEACHER")))
                .andExpect(status().isForbidden());
        mvc.perform(get(endpoint).param("allocationId", "learning-progress-allocation")
                        .with(as("learner", "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test void learningProgressMongoBatchMeasurementsStayIndependentOfAudienceAndNodeCount() throws Exception {
        var mvc = webAppContextSetup(context).apply(springSecurity()).build();
        var objectMapper = mapper;
        var findCounts = new java.util.ArrayList<Integer>();
        for (int[] dimensions : new int[][] {{30, 20}, {50, 50}, {100, 100}}) {
            int studentCount = dimensions[0];
            int nodeCount = dimensions[1];
            String suffix = studentCount + "x" + nodeCount;
            String classId = "learning-progress-perf-class-" + suffix;
            String allocationId = "learning-progress-perf-allocation-" + suffix;
            String roadmapId = "learning-progress-perf-roadmap-" + suffix;
            java.util.List<Classroom.Student> students = java.util.stream.IntStream.range(0, studentCount)
                    .mapToObj(index -> new Classroom.Student("perf-student-" + index, "Student " + index,
                            java.time.Instant.EPOCH, "enrollment-" + index)).toList();
            Classroom classroom = new Classroom();
            classroom.setId(classId);
            classroom.setName("Performance fixture " + suffix);
            classroom.setOwnerId("teacher");
            classroom.setStudents(students);
            mongo.insert(classroom);
            mongo.insert(ClassRoadmapAllocation.builder().id(allocationId).classId(classId)
                    .roadmapId(roadmapId).roadmapVersionId("published-v1").build());

            var nodes = java.util.stream.IntStream.range(0, nodeCount)
                    .mapToObj(index -> com.techmap.roadmap.entity.Node.builder().nodeId("perf-topic-" + index)
                            .label("Topic " + index).nodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE).build())
                    .toList();
            org.mockito.Mockito.when(versions.getCurrent(roadmapId)).thenReturn(
                    com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                            .name("Performance plan " + suffix).nodes(nodes).build());

            var evidence = new java.util.ArrayList<com.techmap.roadmap.entity.NodeProgressTracking>();
            long expectedCompleted = 0;
            for (int studentIndex = 0; studentIndex < studentCount; studentIndex++) {
                for (int nodeIndex = 0; nodeIndex < nodeCount; nodeIndex++) {
                    var status = (studentIndex + nodeIndex) % 2 == 0
                            ? com.techmap.roadmap.enums.ENodeStatus.DONE
                            : com.techmap.roadmap.enums.ENodeStatus.IN_PROGRESS;
                    if (status == com.techmap.roadmap.enums.ENodeStatus.DONE) expectedCompleted++;
                    evidence.add(com.techmap.roadmap.entity.NodeProgressTracking.builder()
                            .userId("perf-student-" + studentIndex).roadmapId(roadmapId)
                            .roadmapVersionId("published-v1").allocationId(allocationId)
                            .nodeId("perf-topic-" + nodeIndex).trackingStatus(status).build());
                }
            }
            mongo.insertAll(evidence);

            MONGO_FIND_COMMANDS.set(0);
            long startedAt = System.nanoTime();
            var response = mvc.perform(get("/api/classes/" + classId + "/learning-progress")
                            .param("allocationId", allocationId).param("page", "0").param("size", "100")
                            .with(as("teacher", "TEACHER")))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            long durationMillis = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
            int findCount = MONGO_FIND_COMMANDS.get();
            findCounts.add(findCount);

            var result = objectMapper.readTree(response).get("result");
            long returnedCells = 0;
            for (var student : result.get("allocation").get("students")) returnedCells += student.get("cells").size();
            org.assertj.core.api.Assertions.assertThat(result.get("allocation").get("students").size())
                    .isEqualTo(studentCount);
            org.assertj.core.api.Assertions.assertThat(returnedCells).isEqualTo((long) studentCount * nodeCount);
            org.assertj.core.api.Assertions.assertThat(result.get("allocation").get("progress").get("completed").asLong())
                    .isEqualTo(expectedCompleted);
            org.assertj.core.api.Assertions.assertThat(result.get("allocation").get("progress").get("total").asLong())
                    .isEqualTo((long) studentCount * nodeCount);
            System.out.printf("CLP_MONGO_PERF students=%d nodes=%d findCommands=%d durationMs=%d payloadBytes=%d returnedCells=%d completedPairs=%d totalPairs=%d%n",
                    studentCount, nodeCount, findCount, durationMillis,
                    response.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, returnedCells,
                    expectedCompleted, (long) studentCount * nodeCount);
        }
        org.assertj.core.api.Assertions.assertThat(findCounts).containsOnly(findCounts.getFirst());
    }

    private String createAndJoin(org.springframework.test.web.servlet.MockMvc mvc, String name) throws Exception {
        var body = mvc.perform(post("/api/classes").with(as("teacher", "TEACHER"))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(new ClassDtos.SaveRequest(name, ""))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var classroom = mapper.readTree(body).get("result");
        mvc.perform(post("/api/classes/join").with(as("learner", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(new ClassDtos.JoinRequest(classroom.get("joinCode").asText()))))
                .andExpect(status().isOk());
        return classroom.get("classId").asText();
    }

    @Test void realControllerSecurityAndDatabaseSupportTheClassLifecycle() throws Exception {
        var mvc = webAppContextSetup(context).apply(springSecurity()).build();
        var created = mvc.perform(post("/api/classes").with(as("teacher-1", "TEACHER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Java A\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var body = mapper.readTree(created).get("result");
        String classId = body.get("classId").asText();
        String code = body.get("joinCode").asText();
        String joinBody = mapper.writeValueAsString(new ClassDtos.JoinRequest(code));

        mvc.perform(get("/api/classes/" + classId).with(as("teacher-2", "TEACHER")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/classes/" + classId).with(as("student-1", "STUDENT")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/classes/invitations/preview").with(as("student-1", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON).content(joinBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.joined").value(false))
                .andExpect(jsonPath("$.result.students").doesNotExist())
                .andExpect(jsonPath("$.result.joinCode").doesNotExist());
        for (String student : new String[] {"student-1", "student-1", "student-2"}) {
            mvc.perform(post("/api/classes/join").with(as(student, "STUDENT"))
                            .contentType(MediaType.APPLICATION_JSON).content(joinBody))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.result.joinCode").doesNotExist());
        }
        mvc.perform(get("/api/classes/" + classId).with(as("teacher-1", "TEACHER")))
                .andExpect(jsonPath("$.result.studentCount").value(2));
        mvc.perform(put("/api/classes/" + classId).with(as("teacher-2", "TEACHER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Hijacked\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/classes/" + classId).with(as("teacher-1", "TEACHER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Java Updated\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.name").value("Java Updated"))
                .andExpect(jsonPath("$.result.studentCount").value(2));
        mvc.perform(delete("/api/classes/" + classId + "/students/student-1").with(as("teacher-1", "TEACHER")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/classes/" + classId).with(as("student-1", "STUDENT")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/classes").with(as("student-1", "STUDENT")))
                .andExpect(jsonPath("$.result.length()").value(0));
        mvc.perform(delete("/api/classes/" + classId + "/membership").with(as("student-2", "STUDENT")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/classes/" + classId).with(as("teacher-1", "TEACHER")))
                .andExpect(jsonPath("$.result.studentCount").value(0));
    }
}
