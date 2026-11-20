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
    @Configuration
    @EnableWebMvc
    @Import({ClassController.class, ClassService.class, ClassesDashboardController.class, ClassesDashboardService.class, ClassesProgressService.class, SecurityConfig.class,
            JwtAuthenticationEntryPoint.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean(destroyMethod = "close") MongoClient mongoClient() {
            return MongoClients.create(System.getenv("C1_TEST_MONGO_URI"));
        }
        @Bean MongoTemplate mongoTemplate(MongoClient client) {
            return new MongoTemplate(client, "c1_test_api_" + UUID.randomUUID().toString().replace("-", ""));
        }
        @Bean com.techmap.roadmap.grpc.client.IProfileGrpcClient profileClient() {
            return org.mockito.Mockito.mock(com.techmap.roadmap.grpc.client.IProfileGrpcClient.class);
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
