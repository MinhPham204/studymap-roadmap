package com.techmap.classes;

import com.fasterxml.jackson.databind.JsonNode;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.roadmap.config.security.JwtAuthenticationEntryPoint;
import com.techmap.roadmap.config.security.SecurityConfig;
import com.techmap.shared.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringJUnitConfig(ClassGroupApiIntegrationTest.Config.class)
@WebAppConfiguration
@EnabledIfEnvironmentVariable(named = "C1_TEST_MONGO_URI", matches = ".+")
class ClassGroupApiIntegrationTest {
    @Configuration
    @EnableWebMvc
    @Import({ClassController.class, ClassService.class, ClassGroupController.class, ClassGroupService.class,
            SecurityConfig.class, JwtAuthenticationEntryPoint.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean(destroyMethod = "close") MongoClient mongoClient() {
            return MongoClients.create(System.getenv("C1_TEST_MONGO_URI"));
        }
        @Bean MongoTemplate mongoTemplate(MongoClient client) {
            return new MongoTemplate(client, "c2_test_groups_" + UUID.randomUUID().toString().replace("-", ""));
        }
        @Bean com.fasterxml.jackson.databind.ObjectMapper objectMapper() {
            return new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired MongoTemplate mongo;
    @Autowired ClassService classes;
    @Autowired ClassGroupService groups;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper mapper;
    MockMvc mvc;
    ClassDtos.ClassResponse classroom;
    String path;

    @BeforeEach void setup() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
        classroom = classes.create(new ClassDtos.SaveRequest("Java A", null), "teacher-1");
        classes.join(classroom.joinCode(), "s1", "Student One");
        classes.join(classroom.joinCode(), "s2", "Student Two");
        path = "/api/classes/" + classroom.classId() + "/groups";
    }

    @AfterEach void cleanup() {
        // This database is created exclusively by this test context.
        mongo.getDb().drop();
    }

    private org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor as(String id, String role) {
        return jwt().jwt(j -> j.subject(id).claim("name", id))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private String body(String name, String... students) throws Exception {
        return mapper.writeValueAsString(new ClassGroupDtos.SaveGroupRequest(name, List.of(students)));
    }

    private JsonNode create(String name, String... students) throws Exception {
        String json = mvc.perform(post(path).with(as("teacher-1", "TEACHER"))
                        .contentType(MediaType.APPLICATION_JSON).content(body(name, students)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(json).get("result");
    }

    @Test void createReloadRenameChangeMembersAndDelete() throws Exception {
        var created = create(" Team One ", "s1", "s1");
        String id = created.get("groupId").asText();
        assertThat(created.get("name").asText()).isEqualTo("Team One");
        assertThat(created.get("members").size()).isEqualTo(1);
        assertThat(mongo.findById(id, ClassGroup.class).getClassId()).isEqualTo(classroom.classId());
        // A new service instance reads the saved MongoDB record, not an in-memory list.
        assertThat(new ClassGroupService(mongo, classes).list(classroom.classId(), "teacher-1"))
                .extracting(ClassGroupDtos.GroupResponse::groupId).containsExactly(id);
        mvc.perform(put(path + "/" + id).with(as("teacher-1", "TEACHER"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("Team Two", "s2")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.name").value("Team Two"))
                .andExpect(jsonPath("$.result.members[0].userId").value("s2"));
        mvc.perform(get(path).with(as("s1", "STUDENT"))).andExpect(jsonPath("$.result.length()").value(0));
        mvc.perform(get(path).with(as("s2", "STUDENT"))).andExpect(jsonPath("$.result[0].name").value("Team Two"));
        mvc.perform(delete(path + "/" + id).with(as("teacher-1", "TEACHER"))).andExpect(status().isOk());
        assertThat(mongo.findById(id, ClassGroup.class)).isNull();
    }

    @Test void unauthenticatedAndWrongRolesCannotManageGroups() throws Exception {
        String id = create("Team", "s1").get("groupId").asText();
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body("Team")))
                .andExpect(status().isUnauthorized());
        for (String role : new String[] {"STUDENT", "ADMIN"}) {
            mvc.perform(post(path).with(as("s1", role)).contentType(MediaType.APPLICATION_JSON).content(body("Team")))
                    .andExpect(status().isForbidden());
            mvc.perform(put(path + "/" + id).with(as("s1", role)).contentType(MediaType.APPLICATION_JSON).content(body("Changed")))
                    .andExpect(status().isForbidden());
            mvc.perform(delete(path + "/" + id).with(as("s1", role))).andExpect(status().isForbidden());
        }
        assertThat(groups.list(classroom.classId(), "teacher-1").getFirst().name()).isEqualTo("Team");
    }

    @Test void outsidersCannotReadOrMutateBySubstitutingClassId() throws Exception {
        String id = create("Private Team", "s1").get("groupId").asText();
        for (String outsider : new String[] {"teacher-2", "s3"}) {
            String role = outsider.startsWith("teacher") ? "TEACHER" : "STUDENT";
            mvc.perform(get(path).with(as(outsider, role))).andExpect(status().isForbidden());
        }
        mvc.perform(post(path).with(as("teacher-2", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(body("Hacked")))
                .andExpect(status().isForbidden());
        mvc.perform(put(path + "/" + id).with(as("teacher-2", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(body("Hacked")))
                .andExpect(status().isForbidden());
        mvc.perform(delete(path + "/" + id).with(as("teacher-2", "TEACHER"))).andExpect(status().isForbidden());
        assertThat(groups.list(classroom.classId(), "teacher-1").getFirst().name()).isEqualTo("Private Team");
    }

    @Test void groupIdsCannotBeMovedAcrossClassesEvenWithSameOwner() throws Exception {
        String id = create("Team", "s1").get("groupId").asText();
        var other = classes.create(new ClassDtos.SaveRequest("Java B", null), "teacher-1");
        String wrongPath = "/api/classes/" + other.classId() + "/groups/" + id;
        mvc.perform(put(wrongPath).with(as("teacher-1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(body("Hacked")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(1033));
        mvc.perform(delete(wrongPath).with(as("teacher-1", "TEACHER"))).andExpect(status().isNotFound());
        assertThat(groups.list(other.classId(), "teacher-1")).isEmpty();
        assertThat(groups.list(classroom.classId(), "teacher-1").getFirst().name()).isEqualTo("Team");
    }

    @Test void invalidNamesAndMembersAreRejectedWithoutPartialWrites() throws Exception {
        String id = create("Original", "s1").get("groupId").asText();
        var other = classes.create(new ClassDtos.SaveRequest("Other", null), "teacher-2");
        classes.join(other.joinCode(), "outsider", "Outsider");
        for (String name : new String[] {"", "   ", "x".repeat(201)}) {
            mvc.perform(post(path).with(as("teacher-1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(body(name)))
                    .andExpect(status().isBadRequest());
        }
        for (String json : new String[] {body("Changed", "outsider"), body("Changed", "teacher-1"),
                body("Changed", "s1", "missing"), body("Changed", " "), "{\"name\":\"Changed\",\"studentIds\":null}"}) {
            mvc.perform(put(path + "/" + id).with(as("teacher-1", "TEACHER"))
                            .contentType(MediaType.APPLICATION_JSON).content(json)).andExpect(status().isBadRequest());
        }
        var saved = groups.list(classroom.classId(), "teacher-1");
        assertThat(saved).hasSize(1);
        assertThat(saved.getFirst().name()).isEqualTo("Original");
        assertThat(saved.getFirst().members()).extracting(Classroom.Student::userId).containsExactly("s1");
    }

    @Test void studentsOnlySeeTheirOwnGroupsAndNoInvitationCredentials() throws Exception {
        create("Own Team", "s1");
        create("Other Team", "s2");
        create("Empty Team");
        mvc.perform(get(path).with(as("s1", "STUDENT"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.length()").value(1))
                .andExpect(jsonPath("$.result[0].name").value("Own Team"))
                .andExpect(jsonPath("$.result[0].joinCode").doesNotExist());
        mvc.perform(get(path).with(as("teacher-1", "TEACHER")))
                .andExpect(jsonPath("$.result.length()").value(3));
    }

    @Test void leavingRemovalAndRejoiningDoNotRestoreStaleGroupMembership() throws Exception {
        String id = create("Team", "s1", "s2").get("groupId").asText();
        mvc.perform(delete("/api/classes/" + classroom.classId() + "/membership").with(as("s1", "STUDENT")))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/classes/" + classroom.classId() + "/students/s2").with(as("teacher-1", "TEACHER")))
                .andExpect(status().isOk());
        mvc.perform(get(path).with(as("s1", "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(as("s2", "STUDENT"))).andExpect(status().isForbidden());
        assertThat(groups.list(classroom.classId(), "teacher-1").getFirst().members()).isEmpty();
        for (String student : new String[] {"s1", "s2"}) {
            classes.join(classroom.joinCode(), student, student);
            mvc.perform(get(path).with(as(student, "STUDENT"))).andExpect(jsonPath("$.result.length()").value(0));
        }
        mvc.perform(put(path + "/" + id).with(as("teacher-1", "TEACHER"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("Team", "s1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.members.length()").value(1));
        mvc.perform(get(path).with(as("s1", "STUDENT"))).andExpect(jsonPath("$.result.length()").value(1));
    }

    @Test void concurrentRosterDepartureLeavesStoredGroupMembershipIneffective() {
        // Simulate a group write based on a roster snapshot taken before leave/rejoin.
        var staleRoster = classes.detail(classroom.classId(), "teacher-1").students();
        classes.leave(classroom.classId(), "s1");
        classes.join(classroom.joinCode(), "s1", "New enrollment");
        var stale = new ClassGroup();
        stale.setId(UUID.randomUUID().toString());
        stale.setClassId(classroom.classId());
        stale.setName("Stale");
        stale.setMembers(staleRoster.stream().filter(s -> s.userId().equals("s1")).toList());
        stale.setCreatedAt(Instant.now());
        mongo.insert(stale);
        assertThat(groups.list(classroom.classId(), "s1")).isEmpty();
        assertThat(groups.list(classroom.classId(), "teacher-1").getFirst().members()).isEmpty();
    }

    @Test void enrollmentIdentityPreventsReactivationEvenIfTimestampsMatch() throws Exception {
        create("Team", "s1");
        var original = classes.detail(classroom.classId(), "teacher-1").students().getFirst();
        classes.leave(classroom.classId(), "s1");
        classes.join(classroom.joinCode(), "s1", "New enrollment");
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("_id").is(classroom.classId())
                                .and("students.userId").is("s1")),
                new org.springframework.data.mongodb.core.query.Update().set("students.$.joinedAt", original.joinedAt()),
                Classroom.class);
        assertThat(groups.list(classroom.classId(), "s1")).isEmpty();
    }

    @Test void legacyEnrollmentWithoutIdentityRemainsUsableUntilTheStudentLeaves() {
        var stored = mongo.findById(classroom.classId(), Classroom.class);
        stored.setStudents(List.of(new Classroom.Student("s1", "Legacy student", Instant.parse("2026-01-01T00:00:00Z"), null)));
        mongo.save(stored);
        groups.create(classroom.classId(), new ClassGroupDtos.SaveGroupRequest("Legacy team", List.of("s1")), "teacher-1");
        assertThat(groups.list(classroom.classId(), "s1")).hasSize(1);
        classes.leave(classroom.classId(), "s1");
        classes.join(classroom.joinCode(), "s1", "New enrollment");
        assertThat(groups.list(classroom.classId(), "s1")).isEmpty();
    }
}
