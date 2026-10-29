package com.techmap.classes;

import com.techmap.roadmap.messaging.NotificationEventMessage;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(LearningAlertApiIntegrationTest.Config.class)
@WebAppConfiguration
@EnabledIfEnvironmentVariable(named = "C1_TEST_MONGO_URI", matches = ".+")
class LearningAlertApiIntegrationTest extends ClassDashboardApiIntegrationTest {
    @Configuration
    @Import({ClassDashboardApiIntegrationTest.Config.class, LearningAlertController.class})
    static class Config {
        @Bean LearningAlertService alerts(MongoTemplate mongo, ClassService classes, ClassDashboardService dashboards,
                                          NotificationStreamPublisher publisher, StudyProgressApiIntegrationTest.MutableClock clock) {
            return new LearningAlertService(mongo, classes, dashboards, publisher, clock);
        }
    }
    @Autowired LearningAlertService alerts;
    @BeforeEach void prepareAlerts() {
        clock.now = Instant.parse("2026-11-01T01:00:00Z");
        setDeadline(clock.instant().plusSeconds(86400)); reset(publisher);
    }
    private void setDeadline(Instant deadline) {
        var current = allocations.detail(allocation.classId(), allocation.allocationId(), "t1");
        allocation = allocations.schedule(allocation.classId(), allocation.allocationId(), new AllocationDtos.ScheduleRequest(
                new AllocationDtos.Schedule(Instant.parse("2026-01-01T00:00:00Z"), deadline, Map.of()), current.revision()), "t1");
    }
    private Classroom classroom() { return mongo.findById(allocation.classId(), Classroom.class); }
    @Test void scheduledEightOnlyBoundaryAndDedup() {
        clock.advance(-1); alerts.scheduledScan(); assertThat(alerts.list(allocation.classId(), "s1")).isEmpty();
        clock.advance(1); alerts.scheduledScan();
        assertThat(alerts.list(allocation.classId(), "s1")).hasSize(1).allMatch(a -> a.getType().equals("DUE_SOON"));
        alerts.scheduledScan();
        verify(publisher, times(2)).publish(argThat(m -> m.getTemplateKey().equals("CLASS_LEARNING_ALERT")));
        clock.advance(86401); alerts.scanClass(classroom(), clock.instant());
        assertThat(alerts.list(allocation.classId(), "s1")).hasSize(1).allMatch(a -> a.getType().equals("OVERDUE"));
    }
    @Test void deliveryFailurePersistsThenRetryAndEditedDeadlineCancels() {
        doThrow(new IllegalStateException("isolated transport unavailable")).when(publisher).publish(any());
        alerts.scanClass(classroom(), clock.instant());
        assertThat(alerts.list(allocation.classId(), "s1").getFirst().getSentAt()).isNull();
        reset(publisher); alerts.scanClass(classroom(), clock.instant());
        assertThat(alerts.list(allocation.classId(), "s1").getFirst().getSentAt()).isNotNull();
        setDeadline(null); assertThat(alerts.list(allocation.classId(), "s1")).isEmpty();
        reset(publisher); alerts.scanClass(classroom(), clock.instant()); verifyNoInteractions(publisher);
    }
    @Test void removedAndRejoinedEnrollmentCannotReadOldAlert() throws Exception {
        alerts.scanClass(classroom(), clock.instant()); var old = alerts.list(allocation.classId(), "s1").getFirst().getId();
        classes.leave(allocation.classId(), "s1");
        fixture.mvc.perform(get("/api/classes/" + allocation.classId() + "/learning-alerts").with(fixture.as("s1", "STUDENT"))).andExpect(status().isForbidden());
        var c = classroom(); var students = new ArrayList<>(c.getStudents()); students.add(new Classroom.Student("s1", "Learner", clock.instant())); c.setStudents(students); mongo.save(c);
        assertThat(alerts.list(allocation.classId(), "s1")).isEmpty(); alerts.scanClass(classroom(), clock.instant());
        assertThat(alerts.list(allocation.classId(), "s1")).hasSize(1).noneMatch(a -> a.getId().equals(old));
    }
    @Test void inactiveGoesOnlyToTeacherAndCurrentStudentCannotReadOthers() throws Exception {
        var c = classroom(); c.setStudents(c.getStudents().stream().map(s -> new Classroom.Student(s.userId(), s.displayName(), clock.instant().minus(Duration.ofDays(7)), s.enrollmentId())).toList()); mongo.save(c);
        alerts.scanClass(c, clock.instant());
        assertThat(alerts.list(c.getId(), "t1").stream().filter(a -> a.getType().equals("INACTIVE"))).hasSize(2).allMatch(a -> a.getReceiverId().equals("t1"));
        assertThat(alerts.list(c.getId(), "s1")).hasSize(1).allMatch(a -> a.getReceiverId().equals("s1"));
        fixture.mvc.perform(get("/api/classes/" + c.getId() + "/learning-alerts").with(fixture.as("outsider", "STUDENT"))).andExpect(status().isForbidden());
    }
    @Test void pendingSubmissionCompletesRequiredAssignmentAndRejectRestoresAlert() {
        var p = plans.get(allocation.classId(), allocation.allocationId(), allocation.versionId(), "t1");
        plans.save(allocation.classId(), allocation.allocationId(), allocation.versionId(), new StudyPlan.SaveRequest(p.getActivities().stream().map(x ->
                new StudyPlan.Activity(x.key(), x.kind(), x.nodeId() == null ? "n1" : x.nodeId(), x.title(), x.url(), x.key().equals("ASSIGNMENT:assignment1"), x.durationSeconds(), x.quizIds())).toList(), p.getRevision()), "t1");
        var scope = new com.techmap.learning.entity.LearningScope(allocation.classId(), allocation.allocationId(), allocation.versionId(), "assignment1");
        var submission = com.techmap.learning.entity.AssignmentSubmission.builder().assignmentId(scope.instanceId()).roadmapId("r1").scope(scope)
                .studentId("s1").submittedAt(Date.from(clock.instant())).status(com.techmap.learning.enums.ESubmissionStatus.PENDING).build(); mongo.insert(submission);
        alerts.scanClass(classroom(), clock.instant()); assertThat(alerts.list(allocation.classId(), "s1")).isEmpty();
        submission.setStatus(com.techmap.learning.enums.ESubmissionStatus.REJECTED); mongo.save(submission);
        alerts.scanClass(classroom(), clock.instant()); assertThat(alerts.list(allocation.classId(), "s1")).hasSize(1);
    }
    @Test void versionSwitchMakesOldAlertIneligible() {
        alerts.scanClass(classroom(), clock.instant()); assertThat(alerts.list(allocation.classId(), "s1")).hasSize(1);
        var next = versions.publish("r1", new AllocationDtos.PublishRequest(List.of("q1"), List.of(), List.of(), true), "t1");
        allocations.switchVersion(allocation.classId(), allocation.allocationId(), new AllocationDtos.SwitchRequest(next.versionId(), List.of("QUIZ:q1"), allocation.revision()), "t1");
        assertThat(alerts.list(allocation.classId(), "s1")).isEmpty();
    }
    @Test void groupRevocationCancelsPendingAlerts() {
        var group = groups.create(allocation.classId(), new ClassGroupDtos.SaveGroupRequest("Only One", List.of("s1")), "t1");
        var entity = mongo.findById(allocation.allocationId(), ClassAllocation.class); entity.setGroupId(group.groupId()); mongo.save(entity);
        doThrow(new IllegalStateException("isolated transport unavailable")).when(publisher).publish(any());
        alerts.scanClass(classroom(), clock.instant()); assertThat(alerts.list(allocation.classId(), "s1")).hasSize(1);
        assertThat(alerts.list(allocation.classId(), "s2")).isEmpty();
        groups.edit(allocation.classId(), group.groupId(), new ClassGroupDtos.SaveGroupRequest("Only One", List.of()), "t1");
        reset(publisher); alerts.scanClass(classroom(), clock.instant()); verifyNoInteractions(publisher);
        assertThat(alerts.list(allocation.classId(), "s1")).isEmpty();
    }
}
