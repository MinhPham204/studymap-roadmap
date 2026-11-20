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
    @Import({ClassController.class, ClassAuditController.class, ClassAuditService.class, ClassAnnouncementController.class, ClassAnnouncementService.class, ClassService.class, ClassGroupService.class,
            SecurityConfig.class, JwtAuthenticationEntryPoint.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean(destroyMethod = "close") MongoClient client() { return MongoClients.create(System.getenv("C1_TEST_MONGO_URI")); }
        @Bean MongoTemplate mongo(MongoClient client) { return new MongoTemplate(client, "c2_test_ann_" + UUID.randomUUID().toString().replace("-", "")); }
        @Bean NotificationStreamPublisher publisher() { return mock(NotificationStreamPublisher.class); }
        @Bean com.techmap.roadmap.grpc.client.IProfileGrpcClient profiles() {
            return mock(com.techmap.roadmap.grpc.client.IProfileGrpcClient.class);
        }
        @Bean com.fasterxml.jackson.databind.ObjectMapper mapper() { return new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules(); }
    }
    @Autowired WebApplicationContext context;
    @Autowired MongoTemplate mongo;
    @Autowired ClassService classes;
    @Autowired ClassGroupService groups;
    @Autowired ClassAnnouncementService announcements;
    @Autowired ClassAuditService audit;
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

    @Test void editPinDeleteReloadAndRequestReplayAreDurable() throws Exception {
        var create = request(null);
        var saved = announcements.create(classroom.classId(), create, "t1");
        String item = path + "/" + saved.announcementId();
        var edit = new ClassAnnouncementDtos.EditAnnouncementRequest(UUID.randomUUID().toString(), 0L, "Updated", "New body");
        mvc.perform(put(item).with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(edit)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.revision").value(1))
                .andExpect(jsonPath("$.result.updatedAt").exists());
        var pin = new ClassAnnouncementDtos.PinAnnouncementRequest(UUID.randomUUID().toString(), 1L, true);
        mvc.perform(patch(item + "/pin").with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(pin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.pinned").value(true));
        // Replaying an earlier edit returns its original result without reverting the later pin.
        assertThat(announcements.edit(classroom.classId(), saved.announcementId(), edit, "t1").revision()).isEqualTo(1);
        assertThat(announcements.create(classroom.classId(), create, "t1").title()).isEqualTo("Updated");
        mvc.perform(get(path).with(as("s1", "STUDENT"))).andExpect(jsonPath("$.result[0].revision").value(2))
                .andExpect(jsonPath("$.result[0].body").value("New body"));
        String deleteId = UUID.randomUUID().toString();
        for (int i = 0; i < 2; i++) mvc.perform(delete(item).param("requestId", deleteId).param("expectedRevision", "2")
                .with(as("t1", "TEACHER"))).andExpect(status().isOk());
        mvc.perform(get(path).with(as("s1", "STUDENT"))).andExpect(jsonPath("$.result.length()").value(0));
        mvc.perform(post(item + "/retry").with(as("t1", "TEACHER"))).andExpect(status().isNotFound());
        assertThatThrownBy(() -> announcements.create(classroom.classId(), create, "t1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        var stored = mongo.findById(saved.announcementId(), ClassAnnouncement.class);
        assertThat(stored.getDeletedAt()).isNotNull();
        assertThat(stored.getRevision()).isEqualTo(3);
        assertThat(stored.getMutations()).hasSize(3);
        verify(publisher, times(2)).publish(any());
    }

    @Test void mutationPermissionsCrossClassIdsValidationAndStaleRevisions() throws Exception {
        var saved = announcements.create(classroom.classId(), request(null), "t1");
        String item = path + "/" + saved.announcementId();
        String edit = mapper.writeValueAsString(new ClassAnnouncementDtos.EditAnnouncementRequest(UUID.randomUUID().toString(), 0L, "Edited", "Body"));
        String pin = mapper.writeValueAsString(new ClassAnnouncementDtos.PinAnnouncementRequest(UUID.randomUUID().toString(), 0L, true));
        for (String user : List.of("s1", "t2", "outsider")) {
            String role = user.equals("s1") ? "STUDENT" : "TEACHER";
            mvc.perform(put(item).with(as(user, role)).contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isForbidden());
            mvc.perform(patch(item + "/pin").with(as(user, role)).contentType(MediaType.APPLICATION_JSON).content(pin)).andExpect(status().isForbidden());
            mvc.perform(delete(item).with(as(user, role)).param("requestId", UUID.randomUUID().toString()).param("expectedRevision", "0"))
                    .andExpect(status().isForbidden());
        }
        var other = classes.create(new ClassDtos.SaveRequest("Other", null), "t1");
        String foreign = "/api/classes/" + other.classId() + "/announcements/" + saved.announcementId();
        mvc.perform(put(foreign).with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isNotFound());
        mvc.perform(patch(foreign + "/pin").with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(pin)).andExpect(status().isNotFound());
        mvc.perform(delete(foreign).with(as("t1", "TEACHER")).param("requestId", UUID.randomUUID().toString()).param("expectedRevision", "0"))
                .andExpect(status().isNotFound());
        mvc.perform(put(item).with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isOk());
        mvc.perform(patch(item + "/pin").with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON).content(pin)).andExpect(status().isConflict());
        mvc.perform(delete(item).with(as("t1", "TEACHER")).param("requestId", "bad").param("expectedRevision", "-1"))
                .andExpect(status().isBadRequest());
        assertThat(mongo.findById(saved.announcementId(), ClassAnnouncement.class).getRevision()).isEqualTo(1);
    }

    @Test void legacyDocumentsPreserveOriginalCreateFingerprintAndPinOrdering() {
        var create = request(null);
        var saved = announcements.create(classroom.classId(), create, "t1");
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(saved.announcementId())),
                new org.springframework.data.mongodb.core.query.Update().unset("revision").unset("pinned").unset("mutations").unset("createFingerprint"), ClassAnnouncement.class);
        assertThat(announcements.list(classroom.classId(), "s1").getFirst().revision()).isZero();
        var edit = new ClassAnnouncementDtos.EditAnnouncementRequest(UUID.randomUUID().toString(), 0L, "Changed", "Changed body");
        announcements.edit(classroom.classId(), saved.announcementId(), edit, "t1");
        announcements.create(classroom.classId(), request(null), "t1");
        announcements.pin(classroom.classId(), saved.announcementId(), new ClassAnnouncementDtos.PinAnnouncementRequest(UUID.randomUUID().toString(), 1L, true), "t1");
        assertThat(announcements.list(classroom.classId(), "s1").getFirst().announcementId()).isEqualTo(saved.announcementId());
        assertThat(announcements.create(classroom.classId(), create, "t1").title()).isEqualTo("Changed");
        assertThatThrownBy(() -> announcements.edit(classroom.classId(), saved.announcementId(),
                new ClassAnnouncementDtos.EditAnnouncementRequest(edit.requestId(), 0L, "Different", "Body"), "t1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
    }

    @Test void competingEditsHaveOneWinnerAndIdenticalConcurrentRetriesHaveOneReceipt() throws Exception {
        var saved = announcements.create(classroom.classId(), request(null), "t1");
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var barrier = new java.util.concurrent.CyclicBarrier(2);
            var results = new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
            for (int i = 0; i < 2; i++) {
                final int index = i;
                results.add(pool.submit(() -> {
                    barrier.await();
                    try {
                        announcements.edit(classroom.classId(), saved.announcementId(),
                                new ClassAnnouncementDtos.EditAnnouncementRequest(UUID.randomUUID().toString(), 0L, "Edit " + index, "Body"), "t1");
                        return true;
                    } catch (com.techmap.shared.exception.AppException conflict) {
                        assertThat(conflict.getErrorCode()).isEqualTo(com.techmap.shared.exception.ErrorCode.CLASS_ANNOUNCEMENT_CONFLICT);
                        return false;
                    }
                }));
            }
            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(true, false);
            var same = new ClassAnnouncementDtos.PinAnnouncementRequest(UUID.randomUUID().toString(), 1L, true);
            var a = pool.submit(() -> { barrier.await(); return announcements.pin(classroom.classId(), saved.announcementId(), same, "t1"); });
            var b = pool.submit(() -> { barrier.await(); return announcements.pin(classroom.classId(), saved.announcementId(), same, "t1"); });
            assertThat(a.get()).isEqualTo(b.get());
            var stored = mongo.findById(saved.announcementId(), ClassAnnouncement.class);
            assertThat(stored.getRevision()).isEqualTo(2);
            assertThat(stored.getMutations()).hasSize(2);
        } finally { pool.shutdownNow(); }
    }

    @Test void markdownRoundTripsAndOldListHasPlainFallback() throws Exception {
        String source = "**Prepare**\n- Read [guide](https://example.test)";
        var r = new ClassAnnouncementDtos.CreateAnnouncementRequest(UUID.randomUUID().toString(), "Guide", source, null, "MARKDOWN");
        var saved = announcements.create(classroom.classId(), r, "t1");
        assertThat(saved.body()).isEqualTo("Prepare\n- Read guide");
        assertThat(saved.bodySource()).isEqualTo(source);
        assertThat(announcements.list(classroom.classId(), "s1").getFirst().bodyFormat()).isEqualTo("MARKDOWN");
        mvc.perform(post(path).with(as("t1", "TEACHER")).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(new ClassAnnouncementDtos.CreateAnnouncementRequest(UUID.randomUUID().toString(), "Bad", "<script>x</script>", null, "MARKDOWN"))))
                .andExpect(status().isBadRequest());
    }

    @Test void pageBoundariesUsePermissionsPinTimestampIdAndBoundFilter() throws Exception {
        var group = groups.create(classroom.classId(), new ClassGroupDtos.SaveGroupRequest("Team One", List.of("s1")), "t1");
        var a = announcements.create(classroom.classId(), request(null), "t1");
        var b = announcements.create(classroom.classId(), request(group.groupId()), "t1");
        var c = announcements.create(classroom.classId(), request(null), "t1");
        var time = java.time.Instant.parse("2026-11-20T00:00:00Z");
        mongo.updateMulti(new org.springframework.data.mongodb.core.query.Query(), new org.springframework.data.mongodb.core.query.Update().set("createdAt", time), ClassAnnouncement.class);
        announcements.pin(classroom.classId(), a.announcementId(), new ClassAnnouncementDtos.PinAnnouncementRequest(UUID.randomUUID().toString(), 0L, true), "t1");
        var first = announcements.page(classroom.classId(), "ALL", null, 1, null, "s1");
        assertThat(first.items().getFirst().announcementId()).isEqualTo(a.announcementId());
        var second = announcements.page(classroom.classId(), "ALL", null, 1, first.nextCursor(), "s1");
        var third = announcements.page(classroom.classId(), "ALL", null, 1, second.nextCursor(), "s1");
        assertThat(List.of(second.items().getFirst().announcementId(), third.items().getFirst().announcementId()))
                .containsExactlyInAnyOrder(b.announcementId(), c.announcementId());
        assertThat(third.nextCursor()).isNull();
        assertThat(announcements.page(classroom.classId(), "GROUP", group.groupId(), 20, null, "s1").items().getFirst().audience().displayName()).isEqualTo("Team One");
        assertThat(announcements.page(classroom.classId(), "GROUP", group.groupId(), 20, null, "s2").items()).isEmpty();
        assertThat(announcements.page(classroom.classId(), "WHOLE_CLASS", null, 20, null, "s1").items()).hasSize(2);
        assertThatThrownBy(() -> announcements.page(classroom.classId(), "WHOLE_CLASS", null, 1, first.nextCursor(), "s1")).isInstanceOf(RuntimeException.class);
        groups.delete(classroom.classId(), group.groupId(), "t1");
        assertThat(announcements.page(classroom.classId(), "GROUP", group.groupId(), 20, null, "s1").items()).isEmpty();
        assertThat(announcements.page(classroom.classId(), "GROUP", group.groupId(), 20, null, "t1").items().getFirst().audience().displayName()).isEqualTo("Group unavailable");
        classes.leave(classroom.classId(), "s1");
        assertThatThrownBy(() -> announcements.page(classroom.classId(), "ALL", null, 1, first.nextCursor(), "s1")).isInstanceOf(RuntimeException.class);
        classes.join(classroom.joinCode(), "s1", "Again");
        assertThat(announcements.page(classroom.classId(), "ALL", null, 20, null, "s1").items()).isEmpty();
        classes.join(classroom.joinCode(), "new", "New member");
        assertThat(announcements.page(classroom.classId(), "ALL", null, 20, null, "new").items()).isEmpty();
        mvc.perform(get(path + "/page").param("limit", "51").with(as("t1", "TEACHER"))).andExpect(status().isBadRequest());
    }

    @Test void notificationRevisionsPersistPendingJobsAndRetryAcrossRestarts() {
        var create = request(null);
        doThrow(new IllegalStateException("lost acknowledgement")).when(publisher).publish(any());
        var first = announcements.create(classroom.classId(), create, "t1");
        var captured = org.mockito.ArgumentCaptor.forClass(NotificationEventMessage.class);
        verify(publisher, times(2)).publish(captured.capture());
        var initialIds = captured.getAllValues().stream().map(e -> e.getMetadata().get("eventId")).toList();
        reset(publisher);
        new ClassAnnouncementService(mongo, classes, groups, publisher).create(classroom.classId(), create, "t1");
        verify(publisher, times(2)).publish(captured.capture());
        assertThat(captured.getAllValues().subList(2, 4).stream().map(e -> e.getMetadata().get("eventId"))).containsExactlyElementsOf(initialIds);
        reset(publisher);
        announcements.edit(classroom.classId(), first.announcementId(), new ClassAnnouncementDtos.EditAnnouncementRequest(UUID.randomUUID().toString(), 0L, "Quiet", "Body", "PLAIN_TEXT", false), "t1");
        announcements.retry(classroom.classId(), first.announcementId(), "t1");
        verifyNoInteractions(publisher);
        doThrow(new IllegalStateException("offline")).when(publisher).publish(any());
        var notify = new ClassAnnouncementDtos.EditAnnouncementRequest(UUID.randomUUID().toString(), 1L, "Notify", "Body", "PLAIN_TEXT", true);
        assertThat(announcements.edit(classroom.classId(), first.announcementId(), notify, "t1").pendingNotifications()).isEqualTo(2);
        reset(publisher);
        announcements.create(classroom.classId(), create, "t1");
        verifyNoInteractions(publisher); // A lost create response must not send a later revision.
        classes.leave(classroom.classId(), "s2"); classes.join(classroom.joinCode(), "s2", "Again");
        reset(publisher);
        assertThat(announcements.retry(classroom.classId(), first.announcementId(), "t1").pendingNotifications()).isZero();
        verify(publisher).publish(argThat(e -> e.getReceiverUserId().equals("s1") && !initialIds.contains(e.getMetadata().get("eventId"))));
        announcements.edit(classroom.classId(), first.announcementId(), notify, "t1");
        verify(publisher, times(1)).publish(any());
        doThrow(new IllegalStateException("offline")).when(publisher).publish(any());
        announcements.edit(classroom.classId(), first.announcementId(), new ClassAnnouncementDtos.EditAnnouncementRequest(UUID.randomUUID().toString(), 2L, "Last", "Body", null, true), "t1");
        announcements.delete(classroom.classId(), first.announcementId(), UUID.randomUUID().toString(), 3L, "t1");
        reset(publisher);
        assertThatThrownBy(() -> announcements.retry(classroom.classId(), first.announcementId(), "t1")).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(publisher);
    }

    @Test void settingsFieldsRespectRoleLegacyLimitsAndCurrentViewerJoinDate() {
        var owner = classes.detail(classroom.classId(), "t1");
        assertThat(owner.enrollmentOpen()).isTrue(); assertThat(owner.joinedAt()).isNull();
        assertThat(classes.detail(classroom.classId(), "s1").joinedAt()).isEqualTo(owner.students().stream().filter(s -> s.userId().equals("s1")).findFirst().orElseThrow().joinedAt());
        assertThat(classes.detail(classroom.classId(), "s1").joinCode()).isNull();
        var updated = classes.edit(classroom.classId(), new ClassDtos.SaveRequest("n".repeat(200), "d".repeat(2000), "Fall 2026"), "t1");
        assertThat(updated.academicTerm()).isEqualTo("Fall 2026");
        assertThat(classes.edit(classroom.classId(), new ClassDtos.SaveRequest("Old caller", null), "t1").academicTerm()).isEqualTo("Fall 2026");
        assertThatThrownBy(() -> classes.edit(classroom.classId(), new ClassDtos.SaveRequest("x", null, "a".repeat(101)), "t1")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> classes.edit(classroom.classId(), new ClassDtos.SaveRequest("n".repeat(201), null), "t1")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> classes.edit(classroom.classId(), new ClassDtos.SaveRequest("x", "d".repeat(2001)), "t1")).isInstanceOf(RuntimeException.class);
        for (String user : List.of("s1", "t2")) assertThatThrownBy(() -> classes.edit(classroom.classId(), new ClassDtos.SaveRequest("Denied", null, "No"), user)).isInstanceOf(RuntimeException.class);
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(classroom.classId())),
                new org.springframework.data.mongodb.core.query.Update().unset("academicTerm").unset("enrollmentOpen").unset("settingsRevision"), Classroom.class);
        var legacy = classes.detail(classroom.classId(), "s1");
        assertThat(legacy.academicTerm()).isNull(); assertThat(legacy.enrollmentOpen()).isTrue(); assertThat(legacy.settingsRevision()).isZero();
    }

    @Test void scheduledDeliveryResumesDurableOutboxAndCancelsRevokedRecipients() {
        doThrow(new IllegalStateException("offline")).when(publisher).publish(any());
        var saved = announcements.create(classroom.classId(), request(null), "t1");
        assertThat(mongo.findById(saved.announcementId(), ClassAnnouncement.class).isDeliveryPending()).isTrue();
        classes.leave(classroom.classId(), "s2");
        reset(publisher);
        var restarted = new ClassAnnouncementService(mongo, classes, groups, publisher);
        restarted.dispatchPending(); restarted.dispatchPending();
        verify(publisher).publish(argThat(e -> e.getReceiverUserId().equals("s1")));
        assertThat(mongo.findById(saved.announcementId(), ClassAnnouncement.class).isDeliveryPending()).isFalse();
    }

    @Test void legacySentRecipientsAreNotResentWhenEnablingRevisionDelivery() {
        var saved = announcements.create(classroom.classId(), request(null), "t1");
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(saved.announcementId())),
                new org.springframework.data.mongodb.core.query.Update().unset("deliveries").unset("deliveredEventIds"), ClassAnnouncement.class);
        reset(publisher);
        announcements.retry(classroom.classId(), saved.announcementId(), "t1");
        verifyNoInteractions(publisher);
        announcements.edit(classroom.classId(), saved.announcementId(), new ClassAnnouncementDtos.EditAnnouncementRequest(UUID.randomUUID().toString(), 0L, "Update", "Body", null, true), "t1");
        verify(publisher, times(2)).publish(any());
    }

    @Test void pagingScansPastIneligibleRowsAndHandlesLegacyPinDefaults() {
        var excluded = groups.create(classroom.classId(), new ClassGroupDtos.SaveGroupRequest("Private", List.of("s2")), "t1");
        var visible = announcements.create(classroom.classId(), request(null), "t1");
        var hidden = new java.util.ArrayList<ClassAnnouncement>();
        for (int i = 0; i < 105; i++) {
            var a = new ClassAnnouncement(); a.setId("hidden-" + i); a.setClassId(classroom.classId());
            a.setTitle("Hidden"); a.setBody("Hidden"); a.setGroupId(excluded.groupId());
            a.setCreatedAt(java.time.Instant.now().plusSeconds(i)); a.setRecipients(List.of()); hidden.add(a);
        }
        mongo.insertAll(hidden);
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(visible.announcementId())),
                new org.springframework.data.mongodb.core.query.Update().unset("pinned"), ClassAnnouncement.class);
        var page = announcements.page(classroom.classId(), "ALL", null, 1, null, "s1");
        assertThat(page.items()).extracting(ClassAnnouncementDtos.AnnouncementResponse::announcementId).containsExactly(visible.announcementId());
        assertThat(page.nextCursor()).isNull();
        assertThat(page.items().getFirst().author().displayName()).isEqualTo("Teacher");
    }
    @Test void missingLegacyEnrollmentIdentityDoesNotGrantHistoricalAnnouncementAccess() {
        var saved = announcements.create(classroom.classId(), request(null), "t1");
        var uncertain = new Classroom.Student("s1", "Legacy", null, null);
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(classroom.classId())),
                new org.springframework.data.mongodb.core.query.Update().set("students", List.of(uncertain)), Classroom.class);
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(saved.announcementId())),
                new org.springframework.data.mongodb.core.query.Update().set("recipients", List.of(uncertain)), ClassAnnouncement.class);
        assertThat(announcements.list(classroom.classId(), "s1")).isEmpty();
        assertThat(announcements.page(classroom.classId(), "ALL", null, 20, null, "s1").items()).isEmpty();
        assertThat(classes.detail(classroom.classId(), "s1").joinedAt()).isNull();
    }

    @Test void invitationRotationEnrollmentAndIdempotencyAreEnforced() throws Exception {
        var rotate = new ClassDtos.RevisionRequest(UUID.randomUUID().toString(), 0L);
        var changed = classes.rotateInvitation(classroom.classId(), rotate, "t1");
        assertThat(changed.joinCode()).isNotEqualTo(classroom.joinCode());
        assertThat(classes.rotateInvitation(classroom.classId(), rotate, "t1").joinCode()).isEqualTo(changed.joinCode());
        assertThatThrownBy(() -> classes.preview(classroom.joinCode(), "new")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> classes.join(classroom.joinCode(), "new", "New")).isInstanceOf(RuntimeException.class);
        assertThat(classes.preview(changed.joinCode(), "new").joined()).isFalse();
        var close = new ClassDtos.EnrollmentRequest(UUID.randomUUID().toString(), 1L, false);
        classes.enrollment(classroom.classId(), close, "t1"); classes.enrollment(classroom.classId(), close, "t1");
        assertThatThrownBy(() -> classes.join(changed.joinCode(), "new", "New")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> classes.preview(changed.joinCode(), "new")).isInstanceOf(RuntimeException.class);
        assertThat(classes.detail(classroom.classId(), "s1").enrollmentOpen()).isFalse();
        assertThat(classes.join(changed.joinCode(), "s1", "Again").studentCount()).isEqualTo(2);
        var open = classes.enrollment(classroom.classId(), new ClassDtos.EnrollmentRequest(UUID.randomUUID().toString(), 2L, true), "t1");
        assertThat(classes.join(open.joinCode(), "new", "New").studentCount()).isEqualTo(3);
        String prefix = "/api/classes/" + classroom.classId();
        for (String actor : List.of("s1", "t2")) {
            var auth = as(actor, actor.equals("s1") ? "STUDENT" : "TEACHER");
            mvc.perform(post(prefix + "/invitations/rotate").with(auth).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(rotate))).andExpect(status().isForbidden());
            mvc.perform(patch(prefix + "/enrollment").with(auth).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(close))).andExpect(status().isForbidden());
        }
        assertThatThrownBy(() -> classes.enrollment(classroom.classId(), new ClassDtos.EnrollmentRequest(rotate.requestId(), 0L, false), "t1")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> classes.rotateInvitation(classroom.classId(), new ClassDtos.RevisionRequest(UUID.randomUUID().toString(), 0L), "t1")).isInstanceOf(RuntimeException.class);
    }

    @Test void competingRotationsAndJoinAgainstRevokedCodeRemainConsistent() throws Exception {
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var barrier = new java.util.concurrent.CyclicBarrier(2);
            var a = pool.submit(() -> { barrier.await(); try { classes.rotateInvitation(classroom.classId(), new ClassDtos.RevisionRequest(UUID.randomUUID().toString(), 0L), "t1"); return true; } catch (com.techmap.shared.exception.AppException conflict) { return false; } });
            var b = pool.submit(() -> { barrier.await(); try { classes.rotateInvitation(classroom.classId(), new ClassDtos.RevisionRequest(UUID.randomUUID().toString(), 0L), "t1"); return true; } catch (com.techmap.shared.exception.AppException conflict) { return false; } });
            assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(true, false);
            var c = classes.detail(classroom.classId(), "t1");
            var join = pool.submit(() -> { barrier.await(); try { classes.join(c.joinCode(), "race", "Race"); return true; } catch (com.techmap.shared.exception.AppException conflict) { return false; } });
            var close = pool.submit(() -> { barrier.await(); return classes.enrollment(classroom.classId(), new ClassDtos.EnrollmentRequest(UUID.randomUUID().toString(), c.settingsRevision(), false), "t1"); });
            boolean joined = join.get(); close.get();
            var finalClass = classes.detail(classroom.classId(), "t1");
            assertThat(finalClass.students().stream().anyMatch(s -> s.userId().equals("race"))).isEqualTo(joined);
            assertThat(finalClass.enrollmentOpen()).isFalse();
            assertThatThrownBy(() -> classes.join(c.joinCode(), "after", "After")).isInstanceOf(RuntimeException.class);
        } finally { pool.shutdownNow(); }
    }

    @Test void auditIsAtomicIdempotentScopedAndOmitsPrivateContent() throws Exception {
        var input = request(null);
        var a = announcements.create(classroom.classId(), input, "t1");
        announcements.create(classroom.classId(), input, "t1");
        var edit = new ClassAnnouncementDtos.EditAnnouncementRequest(UUID.randomUUID().toString(), 0L, "Secret changed", "Secret body");
        announcements.edit(classroom.classId(), a.announcementId(), edit, "t1");
        announcements.edit(classroom.classId(), a.announcementId(), edit, "t1");
        announcements.pin(classroom.classId(), a.announcementId(), new ClassAnnouncementDtos.PinAnnouncementRequest(UUID.randomUUID().toString(), 1L, true), "t1");
        announcements.delete(classroom.classId(), a.announcementId(), UUID.randomUUID().toString(), 2L, "t1");
        var details = new ClassDtos.SaveRequest("Tiếng Việt", "Secret description", "Fall", UUID.randomUUID().toString(), 0L);
        classes.edit(classroom.classId(), details, "t1"); classes.edit(classroom.classId(), details, "t1");
        classes.rotateInvitation(classroom.classId(), new ClassDtos.RevisionRequest(UUID.randomUUID().toString(), 1L), "t1");
        classes.enrollment(classroom.classId(), new ClassDtos.EnrollmentRequest(UUID.randomUUID().toString(), 2L, false), "t1");
        var export = audit.export(classroom.classId(), "t1", null, null);
        assertThat(export.events()).hasSize(7);
        assertThat(export.events()).extracting(ClassAuditEvent::action).contains("ANNOUNCEMENT_CREATED", "ANNOUNCEMENT_EDITED", "ANNOUNCEMENT_DELETED", "ANNOUNCEMENT_PINNED", "CLASS_DETAILS_UPDATED", "INVITATION_ROTATED", "ENROLLMENT_CHANGED");
        String json = mapper.writeValueAsString(export);
        assertThat(json).doesNotContain("Secret body", "Secret changed", "Private title", "Secret description", classroom.joinCode());
        assertThatThrownBy(() -> audit.export(classroom.classId(), "s1", null, null)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> audit.export(classroom.classId(), "t2", null, null)).isInstanceOf(RuntimeException.class);
        var other = classes.create(new ClassDtos.SaveRequest("Other", null), "t1");
        assertThat(audit.export(other.classId(), "t1", null, null).events()).isEmpty();
        assertThat(audit.export(other.classId(), "t1", null, null).coverageFrom()).isNull();
        assertThatThrownBy(() -> audit.export(classroom.classId(), "t1", java.time.Instant.now().minus(java.time.Duration.ofDays(91)), java.time.Instant.now())).isInstanceOf(RuntimeException.class);
        String exportPath = "/api/classes/" + classroom.classId() + "/audit/export";
        mvc.perform(get(exportPath).with(as("s1", "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(get(exportPath).with(as("t2", "TEACHER"))).andExpect(status().isForbidden());
        var result = mvc.perform(get(exportPath).with(as("t1", "TEACHER"))).andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(result)).andExpect(status().isOk()).andExpect(header().string("Content-Type", "text/csv; charset=UTF-8"));
        var stored = mongo.findById(a.announcementId(), ClassAnnouncement.class);
        assertThat(stored.getAuditEvents()).hasSize(4);
        assertThatThrownBy(() -> announcements.pin(classroom.classId(), a.announcementId(), new ClassAnnouncementDtos.PinAnnouncementRequest(UUID.randomUUID().toString(), 3L, true), "t1")).isInstanceOf(RuntimeException.class);
        assertThat(mongo.findById(a.announcementId(), ClassAnnouncement.class).getAuditEvents()).hasSize(4);
    }

    @Test void closeBetweenInvitationReadAndJoinWritePreventsEnrollment() {
        var spy = spy(mongo);
        doAnswer(call -> {
            classes.enrollment(classroom.classId(), new ClassDtos.EnrollmentRequest(UUID.randomUUID().toString(), 0L, false), "t1");
            return call.callRealMethod();
        }).when(spy).updateFirst(any(org.springframework.data.mongodb.core.query.Query.class), any(org.springframework.data.mongodb.core.query.Update.class), eq(Classroom.class));
        var service = new ClassService(spy, context.getBean(com.techmap.roadmap.grpc.client.IProfileGrpcClient.class));
        assertThatThrownBy(() -> service.join(classroom.joinCode(), "late", "Late")).isInstanceOf(RuntimeException.class);
        assertThat(classes.detail(classroom.classId(), "t1").students()).noneMatch(s -> s.userId().equals("late"));
    }

    @Test void failedDatabaseMutationCannotLeaveAnAuditOrReceiptBehind() {
        var spy = spy(mongo);
        doThrow(new IllegalStateException("DB write failed")).when(spy).findAndModify(any(org.springframework.data.mongodb.core.query.Query.class),
                any(org.springframework.data.mongodb.core.query.Update.class), any(org.springframework.data.mongodb.core.FindAndModifyOptions.class), eq(Classroom.class));
        var service = new ClassService(spy, context.getBean(com.techmap.roadmap.grpc.client.IProfileGrpcClient.class));
        assertThatThrownBy(() -> service.edit(classroom.classId(), new ClassDtos.SaveRequest("Must not persist", null, null, UUID.randomUUID().toString(), 0L), "t1"))
                .isInstanceOf(IllegalStateException.class);
        var stored = mongo.findById(classroom.classId(), Classroom.class);
        assertThat(stored.getName()).isEqualTo("Java A"); assertThat(stored.getAuditEvents()).isEmpty(); assertThat(stored.getSettingsReceipts()).isEmpty();
    }

    @Test void exportBoundsRowsBeforeStartingCsvStream() {
        var entries = new java.util.ArrayList<ClassAuditEvent>();
        for (int i = 0; i < 10001; i++) entries.add(ClassAuditEvent.of(classroom.classId(), "t1", "CLASS_DETAILS_UPDATED", classroom.classId(), i, List.of("name")));
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(classroom.classId())),
                new org.springframework.data.mongodb.core.query.Update().set("auditEvents", entries), Classroom.class);
        assertThatThrownBy(() -> audit.export(classroom.classId(), "t1", null, null)).isInstanceOf(RuntimeException.class);
    }
}
