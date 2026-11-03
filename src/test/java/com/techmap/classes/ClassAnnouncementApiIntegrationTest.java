package com.techmap.classes;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.roadmap.config.security.JwtAuthenticationEntryPoint;
import com.techmap.roadmap.config.security.SecurityConfig;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.shared.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringJUnitConfig(ClassAnnouncementApiIntegrationTest.Config.class)
@WebAppConfiguration
@EnabledIfEnvironmentVariable(named = "C1_TEST_MONGO_URI", matches = ".+")
class ClassAnnouncementApiIntegrationTest {
    @Configuration @EnableWebMvc
    @Import({ClassAnnouncementController.class, ClassAnnouncementService.class, ClassService.class, ClassGroupService.class,
            SecurityConfig.class, JwtAuthenticationEntryPoint.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean(destroyMethod = "close") MongoClient client() { return MongoClients.create(System.getenv("C1_TEST_MONGO_URI")); }
        @Bean MongoTemplate mongo(MongoClient client) { return new MongoTemplate(client, "c2_test_ann_" + UUID.randomUUID().toString().replace("-", "")); }
        @Bean NotificationStreamPublisher publisher() { return mock(NotificationStreamPublisher.class); }
        @Bean com.fasterxml.jackson.databind.ObjectMapper mapper() { return new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules(); }
    }
    @Autowired WebApplicationContext context;
    @Autowired MongoTemplate mongo;
    @Autowired ClassService classes;
    @Autowired ClassGroupService groups;
    @Autowired ClassAnnouncementService announcements;
    @Autowired NotificationStreamPublisher publisher;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper mapper;
    MockMvc mvc;
    ClassDtos.ClassResponse classroom;
    String path;
    @BeforeEach void setup() {
        reset(publisher);
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
        classroom = classes.create(new ClassDtos.SaveRequest("Java A", null), "t1");
        classes.join(classroom.joinCode(), "s1", "One"); classes.join(classroom.joinCode(), "s2", "Two");
        path = "/api/classes/" + classroom.classId() + "/announcements";
    }
    @AfterEach void cleanup() { mongo.getDb().drop(); }
    private org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor as(String id, String role) {
        return jwt().jwt(j -> j.subject(id)).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
    private ClassAnnouncementDtos.CreateAnnouncementRequest request(String groupId) {
        return new ClassAnnouncementDtos.CreateAnnouncementRequest(UUID.randomUUID().toString(), "Private title", "Private body", groupId);
    }
    @Test void ownerPostsAndReloadsClassAnnouncementWithExactRecipients() throws Exception {
        var request = request(null);
        mvc.perform(post(path).with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.result.pendingNotifications").value(0));
        mvc.perform(get(path).with(as("s1", "STUDENT"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result[0].body").value("Private body"))
                .andExpect(jsonPath("$.result[0].pendingNotifications").doesNotExist());
        var events = org.mockito.ArgumentCaptor.forClass(NotificationEventMessage.class);
        verify(publisher, times(2)).publish(events.capture());
        assertThat(events.getAllValues()).extracting(NotificationEventMessage::getReceiverUserId).containsExactlyInAnyOrder("s1", "s2");
        assertThat(events.getAllValues()).allSatisfy(e -> {
            assertThat(e.getReferenceType()).isEqualTo("CLASS"); assertThat(e.getReferenceId()).isEqualTo(classroom.classId());
            assertThat(e.getMetadata().toString()).doesNotContain("Private body", "Private title");
        });
        assertThat(new ClassAnnouncementService(mongo, classes, groups, publisher).list(classroom.classId(), "s2")).hasSize(1);
    }
    @Test void groupAudienceExcludesOthersNewMembersAndRevokedMembership() throws Exception {
        var group = groups.create(classroom.classId(), new ClassGroupDtos.SaveGroupRequest("Group", List.of("s1")), "t1");
        announcements.create(classroom.classId(), request(group.groupId()), "t1");
        mvc.perform(get(path).with(as("s2", "STUDENT"))).andExpect(jsonPath("$.result.length()").value(0));
        verify(publisher, times(1)).publish(any());
        groups.edit(classroom.classId(), group.groupId(), new ClassGroupDtos.SaveGroupRequest("Group", List.of("s2")), "t1");
        assertThat(announcements.list(classroom.classId(), "s1")).isEmpty();
        assertThat(announcements.list(classroom.classId(), "s2")).isEmpty();
        classes.leave(classroom.classId(), "s1"); classes.join(classroom.joinCode(), "s1", "Again");
        groups.edit(classroom.classId(), group.groupId(), new ClassGroupDtos.SaveGroupRequest("Group", List.of("s1")), "t1");
        assertThat(announcements.list(classroom.classId(), "s1")).isEmpty();
    }
    @Test void failurePersistsAndRetryUsesStableEventIdentityWithoutResendingSuccessfulRecipients() {
        doThrow(new IllegalStateException("Redis unavailable")).when(publisher).publish(any());
        var saved = announcements.create(classroom.classId(), request(null), "t1");
        assertThat(saved.pendingNotifications()).isEqualTo(2);
        assertThat(announcements.list(classroom.classId(), "s1")).hasSize(1);
        reset(publisher);
        var retried = announcements.retry(classroom.classId(), saved.announcementId(), "t1");
        assertThat(retried.pendingNotifications()).isZero();
        announcements.retry(classroom.classId(), saved.announcementId(), "t1");
        verify(publisher, times(2)).publish(any());
    }
    @Test void retriesDoNotNotifyDepartedStudentsOrDeletedGroups() {
        var group = groups.create(classroom.classId(), new ClassGroupDtos.SaveGroupRequest("Group", List.of("s1")), "t1");
        doThrow(new IllegalStateException("Offline")).when(publisher).publish(any());
        var saved = announcements.create(classroom.classId(), request(group.groupId()), "t1");
        groups.delete(classroom.classId(), group.groupId(), "t1"); reset(publisher);
        assertThat(announcements.retry(classroom.classId(), saved.announcementId(), "t1").pendingNotifications()).isZero();
        assertThat(announcements.list(classroom.classId(), "s1")).isEmpty();
        verifyNoInteractions(publisher);
    }
    @Test void repeatedCreateIsIdempotentAndConflictingPayloadIsRejected() throws Exception {
        var request = request(null);
        var first = announcements.create(classroom.classId(), request, "t1");
        assertThat(announcements.create(classroom.classId(), request, "t1").announcementId()).isEqualTo(first.announcementId());
        assertThat(mongo.findAll(ClassAnnouncement.class)).hasSize(1);
        verify(publisher, times(2)).publish(any());
        mvc.perform(post(path).with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(new ClassAnnouncementDtos.CreateAnnouncementRequest(request.requestId(), "Changed", "Changed", null))))
                .andExpect(status().isBadRequest());
    }
    @Test void securityValidationAndIdSubstitutionAreEnforced() throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(as("t2", "TEACHER"))).andExpect(status().isForbidden());
        mvc.perform(post(path).with(as("s1", "STUDENT")).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request(null))))
                .andExpect(status().isForbidden());
        mvc.perform(post(path).with(as("t2", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request(null))))
                .andExpect(status().isForbidden());
        mvc.perform(post(path).with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\"bad\",\"title\":\" \",\"body\":\"x\"}"))
                .andExpect(status().isBadRequest());
        var other = classes.create(new ClassDtos.SaveRequest("Other", null), "t1");
        var group = groups.create(other.classId(), new ClassGroupDtos.SaveGroupRequest("Other group", List.of()), "t1");
        mvc.perform(post(path).with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request(group.groupId()))))
                .andExpect(status().isNotFound());
        var saved = announcements.create(other.classId(), request(null), "t1");
        mvc.perform(post(path + "/" + saved.announcementId() + "/retry").with(as("t1", "TEACHER")))
                .andExpect(status().isNotFound());
        verifyNoInteractions(publisher);
    }
}
