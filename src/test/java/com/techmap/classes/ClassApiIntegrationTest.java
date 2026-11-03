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
    @Import({ClassController.class, ClassService.class, SecurityConfig.class,
            JwtAuthenticationEntryPoint.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean(destroyMethod = "close") MongoClient mongoClient() {
            return MongoClients.create(System.getenv("C1_TEST_MONGO_URI"));
        }
        @Bean MongoTemplate mongoTemplate(MongoClient client) {
            return new MongoTemplate(client, "c1_test_api_" + UUID.randomUUID().toString().replace("-", ""));
        }
        @Bean com.fasterxml.jackson.databind.ObjectMapper objectMapper() {
            return new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        }
    }

    @Autowired WebApplicationContext context;
    @Autowired MongoTemplate mongo;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper mapper;

    @AfterEach void cleanup() { mongo.getDb().drop(); }

    private org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor as(String id, String role) {
        return jwt().jwt(j -> j.subject(id).claim("name", id))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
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
