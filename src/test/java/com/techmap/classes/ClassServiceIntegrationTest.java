package com.techmap.classes;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static com.techmap.classes.ClassDtos.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "C1_TEST_MONGO_URI", matches = ".+")
class ClassServiceIntegrationTest {
    private MongoClient client;
    private MongoTemplate mongo;
    private ClassService service;

    @BeforeEach
    void setup() {
        client = MongoClients.create(System.getenv("C1_TEST_MONGO_URI"));
        mongo = new MongoTemplate(client, "c1_test_" + UUID.randomUUID().toString().replace("-", ""));
        service = new ClassService(mongo, org.mockito.Mockito.mock(com.techmap.roadmap.grpc.client.IProfileGrpcClient.class));
    }

    @AfterEach
    void cleanup() {
        // Only the randomly named database created by this test is removed.
        mongo.getDb().drop();
        client.close();
    }

    private ClassResponse create(String owner) {
        return service.create(new SaveRequest(" Java A ", " Private class "), owner);
    }

    @Test
    void createEditAndReloadPreserveIdentityAndOwnership() {
        var created = create("teacher-1");
        var reloaded = service.detail(created.classId(), "teacher-1");
        assertThat(reloaded.name()).isEqualTo("Java A");
        assertThat(reloaded.description()).isEqualTo("Private class");
        assertThat(reloaded.ownerId()).isEqualTo("teacher-1");
        assertThat(reloaded.joinCode()).isNotEqualTo(created.classId());
        service.edit(created.classId(), new SaveRequest("Java B", null), "teacher-1");
        assertThat(service.detail(created.classId(), "teacher-1").name()).isEqualTo("Java B");
        var current = service.detail(created.classId(), "teacher-1");
        service.edit(created.classId(), new SaveRequest("Java B", null, null, UUID.randomUUID().toString(),
                current.settingsRevision(), null, "violet"), "teacher-1");
        assertThat(service.detail(created.classId(), "teacher-1").classColor()).isEqualTo("violet");
    }

    @Test
    void studentLeaderboardIsPrivateByDefaultAndOnlyOwnerCanEnableIt() {
        var created = create("teacher-1");
        assertThat(created.studentLeaderboardEnabled()).isFalse();
        service.join(created.joinCode(), "student-1", "Student One");
        var enabled = service.studentLeaderboard(created.classId(),
                new StudentLeaderboardRequest(UUID.randomUUID().toString(), created.settingsRevision(), true), "teacher-1");
        assertThat(enabled.studentLeaderboardEnabled()).isTrue();
        assertThat(service.detail(created.classId(), "student-1").studentLeaderboardEnabled()).isTrue();
        assertForbidden(() -> service.studentLeaderboard(created.classId(),
                new StudentLeaderboardRequest(UUID.randomUUID().toString(), enabled.settingsRevision(), false), "student-1"));
    }

    @Test
    void rejectsBlankAndOversizedNamesWithoutPersisting() {
        for (String name : new String[] {"", "   ", "x".repeat(201)}) {
            assertThatThrownBy(() -> service.create(new SaveRequest(name, null), "teacher-1"))
                    .isInstanceOf(AppException.class);
        }
        assertThat(service.list("teacher-1")).isEmpty();
    }

    @Test
    void preventsIdSubstitutionForReadsEditsAndRemoval() {
        var c = create("teacher-1");
        service.join(c.joinCode(), "student-1", "Student One");
        for (String stranger : new String[] {"teacher-2", "student-2"}) {
            assertForbidden(() -> service.detail(c.classId(), stranger));
            assertForbidden(() -> service.edit(c.classId(), new SaveRequest("Hacked", null), stranger));
            assertForbidden(() -> service.remove(c.classId(), "student-1", stranger));
        }
        assertThat(service.detail(c.classId(), "teacher-1").name()).isEqualTo("Java A");
        assertThat(service.detail(c.classId(), "teacher-1").studentCount()).isEqualTo(1);
    }

    @Test
    void invitationPreviewDoesNotJoinAndMemberResponsesHideCredentials() throws Exception {
        var c = create("teacher-1");
        var preview = service.preview(c.joinCode().toUpperCase(), "student-1");
        assertThat(preview.joined()).isFalse();
        assertThat(service.list("student-1")).isEmpty();
        var joined = service.join(c.joinCode(), "student-1", "Student One");
        assertThat(joined.joinCode()).isNull();
        assertThat(joined.students()).isNull();
        assertThat(joined.studentProfiles()).isNull();
        assertThat(service.list("student-1").getFirst().joinCode()).isNull();
        assertThat(service.preview(c.joinCode(), "student-1").joined()).isTrue();
        assertThat(new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules()
                .writeValueAsString(joined)).doesNotContain("joinCode");
    }

    @Test
    void invalidOrUnknownInvitationDoesNotCreateMembership() {
        create("teacher-1");
        for (String code : new String[] {"invalid", UUID.randomUUID().toString()}) {
            assertThatThrownBy(() -> service.join(code, "student-1", "Student"))
                    .isInstanceOfSatisfying(AppException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CLASS_INVITATION_NOT_FOUND));
        }
        assertThat(service.list("student-1")).isEmpty();
    }

    @Test
    void leavingRemovalAndRejoiningRevokeAndRestoreAccess() {
        var c = create("teacher-1");
        service.join(c.joinCode(), "student-1", "Student");
        service.join(c.joinCode(), "student-1", "Student");
        assertThat(service.detail(c.classId(), "teacher-1").studentCount()).isEqualTo(1);
        service.leave(c.classId(), "student-1");
        assertForbidden(() -> service.detail(c.classId(), "student-1"));
        assertThat(service.list("student-1")).isEmpty();
        service.join(c.joinCode(), "student-1", "Student");
        service.remove(c.classId(), "student-1", "teacher-1");
        assertForbidden(() -> service.detail(c.classId(), "student-1"));
        service.join(c.joinCode(), "student-1", "Student");
        assertThat(service.detail(c.classId(), "teacher-1").studentCount()).isEqualTo(1);
    }

    @Test
    void sameStudentInTwoClassesRemainsIndependent() {
        var a = create("teacher-1");
        var b = create("teacher-2");
        service.join(a.joinCode(), "student-1", "Student");
        service.join(b.joinCode(), "student-1", "Student");
        service.leave(a.classId(), "student-1");
        assertThat(service.list("student-1")).extracting(ClassResponse::classId).containsExactly(b.classId());
        assertThat(service.list("teacher-1")).extracting(ClassResponse::classId).containsExactly(a.classId());
    }

    @Test
    void concurrentEnrollmentAndMetadataEditsDoNotLoseOrDuplicateStudents() throws Exception {
        var c = create("teacher-1");
        try (var executor = Executors.newFixedThreadPool(8)) {
            var jobs = IntStream.range(0, 30).<java.util.concurrent.Callable<Void>>mapToObj(i -> () -> {
                service.join(c.joinCode(), "student-" + (i % 5), "Student " + (i % 5));
                service.edit(c.classId(), new SaveRequest("Updated " + i, null), "teacher-1");
                return null;
            }).toList();
            for (var result : executor.invokeAll(jobs)) result.get();
        }
        var result = service.detail(c.classId(), "teacher-1");
        assertThat(result.studentCount()).isEqualTo(5);
        assertThat(result.students()).extracting(Classroom.Student::userId).doesNotHaveDuplicates();
    }

    private void assertForbidden(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }
}
