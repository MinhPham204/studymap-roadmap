package com.techmap.classes;

import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ClassesDashboardServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    private final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    private final ClassesDashboardService service = new ClassesDashboardService(mongo, allocations, versions);

    @Test
    void usesPositionSpecificSubmissionsAndKeepsNextForClassesOutsideTheHighlightLimit() {
        Instant future = Instant.now().plusSeconds(3600);
        var first = allocation("a", "class-a");
        var second = allocation("b", "class-b");
        var unopened = allocation("future", "class-b");
        unopened.setStartAt(future);
        var group = allocation("restricted", "class-b");
        group.setGroupId("other-group");
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of(classroom("class-a"), classroom("class-b")));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(first, second, unopened, group));
        var firstItems = new java.util.ArrayList<>(IntStream.range(0, 6)
                .mapToObj(i -> activity("topic-" + i, future.plusSeconds(i))).toList());
        firstItems.add(activity("no-due", null));
        firstItems.add(activity("expired", Instant.EPOCH));
        when(allocations.learningInventory(first)).thenReturn(firstItems);
        when(allocations.learningInventory(second)).thenReturn(List.of(activity("topic-0", future.plusSeconds(120))));
        var submitted = AssignmentSubmission.builder().allocationId("a").assignmentId("assignment")
                .logicalActivityId("topic-0").submittedAt(new Date()).build();
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(List.of(submitted));

        var result = service.upcoming("student");
        assertThat(result.items()).extracting(ClassesDashboardService.UpcomingItem::logicalActivityId)
                .containsExactly("topic-1", "topic-2", "topic-3", "topic-4", "topic-5");
        assertThat(result.nextByClass().get("class-b").dueAt()).isEqualTo(future.plusSeconds(120));
        assertThat(result.nextByClass().get("class-b").logicalActivityId()).isEqualTo("topic-0");
        org.mockito.Mockito.verify(allocations, org.mockito.Mockito.never()).learningInventory(unopened);
        org.mockito.Mockito.verify(allocations, org.mockito.Mockito.never()).learningInventory(group);
    }

    @Test
    void ordersTiedDeadlinesAndBatchesSubmissionReadsAcrossManyClasses() {
        Instant deadline = Instant.now().plusSeconds(3600);
        var ids = IntStream.rangeClosed(1, 30).mapToObj(i -> "class-%02d".formatted(i)).toList();
        var assigned = ids.reversed().stream().map(id -> allocation("allocation-" + id, id)).toList();
        when(mongo.find(any(Query.class), eq(Classroom.class)))
                .thenReturn(ids.reversed().stream().map(ClassesDashboardServiceTest::classroom).toList());
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(assigned);
        for (var allocation : assigned) {
            when(allocations.learningInventory(allocation))
                    .thenReturn(List.of(activity("topic-b", deadline), activity("topic-a", deadline)));
        }

        var result = service.upcoming("student");

        assertThat(result.items()).extracting(item -> item.classId() + "/" + item.logicalActivityId())
                .containsExactly("class-01/topic-a", "class-01/topic-b", "class-02/topic-a",
                        "class-02/topic-b", "class-03/topic-a");
        assertThat(result.nextByClass()).hasSize(30);
        assertThat(result.nextByClass().get("class-30").logicalActivityId()).isEqualTo("topic-a");
        org.mockito.Mockito.verify(mongo).find(any(Query.class), eq(Classroom.class));
        org.mockito.Mockito.verify(mongo).find(any(Query.class), eq(ClassRoadmapAllocation.class));
        org.mockito.Mockito.verify(mongo).find(any(Query.class), eq(AssignmentSubmission.class));
    }

    @Test
    void listsOnlyCurrentResourcesWithPublishEvidenceForAnAuthorizedAllocation() {
        var classroom = classroom("class-a");
        var assigned = allocation("visible", "class-a");
        assigned.setCreatedAt(Instant.EPOCH.plusSeconds(1));
        var inaccessible = allocation("hidden", "class-a");
        inaccessible.setGroupId("group");
        var publishedAt = Instant.EPOCH.plusSeconds(2);
        var node = com.techmap.roadmap.entity.Node.builder().nodeId("node").resources(List.of(
                com.techmap.roadmap.entity.ResourceNode.builder().resourceId("new").title("New").build(),
                com.techmap.roadmap.entity.ResourceNode.builder().resourceId("old").title("Old").build())).build();
        var published = com.techmap.roadmap.entity.RoadmapPublishedCurrent.builder().roadmapId("roadmap")
                .name("Course").nodes(List.of(node)).outboxEntries(List.of(
                        com.techmap.roadmap.entity.RoadmapPublishedCurrent.OutboxEntry.builder()
                                .createdAt(publishedAt).changes(List.of(resourceChange("new"), resourceChange("removed"))).build())).build();
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of(classroom));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(assigned, inaccessible));
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.RoadmapPublishedCurrent.class)))
                .thenReturn(List.of(published));

        var items = service.recentContent("student");
        assertThat(items).extracting(ClassesDashboardService.RecentItem::title).containsExactly("New", "Course");
        assertThat(items).allMatch(item -> item.allocationId().equals("visible"));
        assertThat(items.getFirst().occurredAt()).isEqualTo(publishedAt);
        assertThat(items.getFirst().nodeId()).isEqualTo("node");
    }

    @Test
    void ordersLegacyRoadmapAllocationsByTheirOwnDatesAndLimitsTies() {
        var ids = IntStream.rangeClosed(1, 7).mapToObj(i -> "class-" + i).toList();
        var classes = ids.stream().map(ClassesDashboardServiceTest::classroom).toList();
        var assigned = ids.reversed().stream().map(id -> {
            var allocation = allocation("allocation-" + id, id);
            allocation.setCreatedAt(id.equals("class-7") ? Instant.EPOCH.plusSeconds(2) : Instant.EPOCH.plusSeconds(1));
            return allocation;
        }).toList();
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(classes);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(assigned);
        when(versions.getCurrent("roadmap")).thenReturn(
                com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                        .name("Legacy roadmap").build());

        var items = service.recentContent("student");

        assertThat(items).extracting(ClassesDashboardService.RecentItem::classId)
                .containsExactly("class-7", "class-1", "class-2", "class-3", "class-4");
        assertThat(items).allMatch(item -> item.type().equals("ROADMAP_ASSIGNED") && item.resourceId() == null);
        assertThat(items.getFirst().occurredAt()).isEqualTo(Instant.EPOCH.plusSeconds(2));
        org.mockito.Mockito.verify(versions).getCurrent("roadmap");
    }

    @Test
    void respectsStartTimeAndMembershipChangesWhileAllowingTheOwnerToRead() {
        var classroom = classroom("class-a");
        classroom.setOwnerId("teacher");
        var upcoming = allocation("future", "class-a");
        upcoming.setStartAt(Instant.now().plusSeconds(3600));
        upcoming.setCreatedAt(Instant.EPOCH);
        var open = allocation("open", "class-a");
        open.setCreatedAt(Instant.EPOCH);
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of(classroom));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(upcoming, open));
        when(versions.getCurrent("roadmap")).thenReturn(
                com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder().name("Published").build());

        assertThat(service.recentContent("student")).extracting(ClassesDashboardService.RecentItem::allocationId)
                .containsExactly("open");
        assertThat(service.recentContent("teacher")).extracting(ClassesDashboardService.RecentItem::allocationId)
                .containsExactly("future", "open");
        classroom.setStudents(List.of());
        assertThat(service.recentContent("student")).isEmpty();
    }

    private static com.techmap.roadmap.entity.RoadmapPublishEvent.Change resourceChange(String id) {
        return com.techmap.roadmap.entity.RoadmapPublishEvent.Change.builder()
                .type("RESOURCE_PUBLISHED").logicalId("node").assetIdAfter(id).build();
    }

    @Test
    void filtersDeadlineBoundaryAndSubmissionStatesWithoutBorrowingLegacyResults() {
        Instant now = Instant.parse("2026-11-19T00:00:00Z");
        var allocation = allocation("a", "class-a");
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of(classroom("class-a")));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        when(allocations.learningInventory(allocation)).thenReturn(List.of(
                activity("boundary", now), activity("expired", now.minusSeconds(1)), activity("no-due", null),
                activity("draft", now.plusSeconds(1)), activity("submitted", now.plusSeconds(1)),
                activity("graded", now.plusSeconds(1)), activity("legacy", now.plusSeconds(1))));
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(List.of(
                AssignmentSubmission.builder().allocationId("a").assignmentId("assignment")
                        .logicalActivityId("draft").status(com.techmap.learning.enums.ESubmissionStatus.PENDING).build(),
                AssignmentSubmission.builder().allocationId("a").assignmentId("assignment")
                        .logicalActivityId("submitted").submittedAt(new Date()).build(),
                AssignmentSubmission.builder().allocationId("a").assignmentId("assignment")
                        .logicalActivityId("graded").status(com.techmap.learning.enums.ESubmissionStatus.GRADED).build(),
                AssignmentSubmission.builder().assignmentId("assignment")
                        .logicalActivityId("legacy").submittedAt(new Date()).build()));

        assertThat(service.upcoming("student", now).items())
                .extracting(ClassesDashboardService.UpcomingItem::logicalActivityId)
                .containsExactly("draft", "legacy");
    }

    @Test
    void classSubmissionQueueReturnsHistoricalRoundsAndCalculatedMissingWithoutWritingDocuments() {
        var classroom = classroom("class-a");
        classroom.setOwnerId("teacher");
        var allocation = allocation("a", "class-a");
        when(mongo.findById("class-a", Classroom.class)).thenReturn(classroom);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        var round = AssignmentSubmission.builder().allocationId("a").assignmentId("assignment")
                .logicalActivityId("submitted").studentId("student").studentName("Student")
                .submissionRound(1).status(com.techmap.learning.enums.ESubmissionStatus.GRADED).grade(85)
                .submittedAt(new Date()).build();
        round.setId("round-1");
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(List.of(round));
        when(allocations.learningInventory(allocation)).thenReturn(List.of(
                activity("submitted", Instant.EPOCH), activity("missing", Instant.EPOCH)));

        var rows = service.submissions("class-a", "teacher");

        assertThat(rows).filteredOn(row -> !row.missing()).hasSize(1)
                .first().satisfies(row -> {
                    assertThat(row.submissionId()).isEqualTo("round-1");
                    assertThat(row.status()).isEqualTo("GRADED");
                    assertThat(row.grade()).isEqualTo(85);
                });
        assertThat(rows).filteredOn(ClassesDashboardService.ClassSubmissionRow::missing).singleElement()
                .satisfies(row -> {
                    assertThat(row.studentId()).isEqualTo("student");
                    assertThat(row.status()).isEqualTo("MISSING");
                    assertThat(row.submissionId()).isNull();
                });
        org.mockito.Mockito.verify(mongo, org.mockito.Mockito.never()).insert(any(AssignmentSubmission.class));
    }

    @Test
    void classSubmissionQueueDeniesTeacherWhoDoesNotOwnClass() {
        var classroom = classroom("class-a");
        classroom.setOwnerId("other-teacher");
        when(mongo.findById("class-a", Classroom.class)).thenReturn(classroom);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.submissions("class-a", "teacher"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
    }

    @Test
    void teacherLeaderboardUsesCurrentRequiredNodesAndCompetitionRanks() {
        var classroom = classroom("class-a");
        classroom.setOwnerId("teacher");
        classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.EPOCH),
                new Classroom.Student("student-2", "Student 2", Instant.EPOCH)));
        var allocation = allocation("a", "class-a");
        allocation.setRoadmapVersionId("published-version");
        var published = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder().name("Published")
                .nodes(List.of(com.techmap.roadmap.entity.Node.builder().nodeId("node-1")
                                .nodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE).build(),
                        com.techmap.roadmap.entity.Node.builder().nodeId("node-2")
                                .nodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE).build())).build();
        var completed = com.techmap.roadmap.entity.NodeProgressTracking.builder().allocationId("a")
                .roadmapVersionId("published-version").userId("student").nodeId("node-1")
                .trackingStatus(com.techmap.roadmap.enums.ENodeStatus.DONE).build();
        when(mongo.findById("class-a", Classroom.class)).thenReturn(classroom);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        when(allocations.learningInventory(allocation)).thenReturn(List.of());
        when(versions.getCurrent("roadmap")).thenReturn(published);
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.NodeProgressTracking.class))).thenReturn(List.of(completed));
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.QuizAttempt.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(List.of());

        var rows = service.leaderboard("class-a", "teacher");

        assertThat(rows).extracting(ClassesDashboardService.LeaderboardEntry::studentId)
                .containsExactly("student", "student-2");
        assertThat(rows.get(0).learningProgress()).isEqualByComparingTo("50.00");
        assertThat(rows.get(0).score()).isEqualByComparingTo("50.00");
        assertThat(rows.get(0).rank()).isEqualTo(1);
        assertThat(rows.get(1).learningProgress()).isEqualByComparingTo("0.00");
        assertThat(rows.get(1).rank()).isEqualTo(2);
        assertThat(rows).allMatch(row -> !row.provisional());
    }

    @Test
    void teacherLeaderboardAppliesCombinedWeightsAndKeepsMissingStudentDataProvisional() {
        var classroom = classroom("class-a");
        classroom.setOwnerId("teacher");
        classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.EPOCH),
                new Classroom.Student("student-2", "Student 2", Instant.EPOCH)));
        var allocation = allocation("a", "class-a");
        allocation.setRoadmapVersionId("published-version");
        Instant due = Instant.now().minusSeconds(3600);
        var quizActivity = new ClassRoadmapAllocationDtos.AllocationActivity("quiz-logical", null, "node-1",
                AssetType.QUIZ, "quiz-asset", "Quiz", true, null, due);
        var assignmentActivity = new ClassRoadmapAllocationDtos.AllocationActivity("assignment-logical", null, "node-2",
                AssetType.ASSIGNMENT, "assignment-asset", "Assignment", true, null, due);
        var published = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder().name("Published")
                .nodes(List.of(com.techmap.roadmap.entity.Node.builder().nodeId("node-1")
                                .nodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE).build(),
                        com.techmap.roadmap.entity.Node.builder().nodeId("node-2")
                                .nodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE).build())).build();
        var completed = com.techmap.roadmap.entity.NodeProgressTracking.builder().allocationId("a")
                .roadmapVersionId("published-version").userId("student").nodeId("node-1")
                .trackingStatus(com.techmap.roadmap.enums.ENodeStatus.DONE).build();
        var submittedAt = due.minusSeconds(60);
        var attempt = com.techmap.learning.entity.QuizAttempt.builder().allocationId("a").logicalActivityId("quiz-logical")
                .assetId("quiz-asset").studentId("student").gradingStatus("SUBMITTED")
                .score(java.math.BigDecimal.valueOf(80)).submittedAt(java.time.LocalDateTime.ofInstant(submittedAt, java.time.ZoneOffset.UTC)).build();
        var submission = AssignmentSubmission.builder().allocationId("a").logicalActivityId("assignment-logical")
                .assignmentId("assignment-asset").studentId("student").studentName("Student").submissionRound(1)
                .status(com.techmap.learning.enums.ESubmissionStatus.GRADED).grade(70).effectiveDeadlineAt(due)
                .submittedAt(java.util.Date.from(submittedAt)).build();
        submission.setId("submission-1");
        when(mongo.findById("class-a", Classroom.class)).thenReturn(classroom);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        when(allocations.learningInventory(allocation)).thenReturn(List.of(quizActivity, assignmentActivity));
        when(versions.getCurrent("roadmap")).thenReturn(published);
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.NodeProgressTracking.class))).thenReturn(List.of(completed));
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.QuizAttempt.class))).thenReturn(List.of(attempt));
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(List.of(submission));

        var rows = service.leaderboard("class-a", "teacher");

        assertThat(rows.get(0).score()).isEqualByComparingTo("68.00");
        assertThat(rows.get(0).learningProgress()).isEqualByComparingTo("50.00");
        assertThat(rows.get(0).quizPerformance()).isEqualByComparingTo("80.00");
        assertThat(rows.get(0).assignmentPerformance()).isEqualByComparingTo("70.00");
        assertThat(rows.get(0).onTimeCompletion()).isEqualByComparingTo("100.00");
        assertThat(rows.get(0).rank()).isEqualTo(1);
        assertThat(rows.get(1).provisional()).isTrue();
        assertThat(rows.get(1).rank()).isNull();
    }

    @Test
    void classMemberStudentCanReadLeaderboardWhileOutsiderIsRejected() {
        var classroom = classroom("class-a");
        classroom.setOwnerId("teacher");
        classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.EPOCH)));
        when(mongo.findById("class-a", Classroom.class)).thenReturn(classroom);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.NodeProgressTracking.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.QuizAttempt.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(List.of());

        var rows = service.leaderboard("class-a", "student");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).studentId()).isEqualTo("student");

        assertThatThrownBy(() -> service.leaderboard("class-a", "outsider"))
                .isInstanceOf(AppException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.CANNOT_ACCESS_RESOURCE);
    }

    @Test
    void classDashboardUsesCurrentPublishedProgressAndRealUpcomingAssignmentDeadlines() {
        var classroom = classroom("class-a");
        classroom.setOwnerId("teacher");
        var allocation = allocation("a", "class-a");
        allocation.setRoadmapVersionId("published-version");
        var published = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder().name("Published")
                .nodes(List.of(com.techmap.roadmap.entity.Node.builder().nodeId("node-1")
                                .nodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE).build(),
                        com.techmap.roadmap.entity.Node.builder().nodeId("node-2")
                                .nodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE).build())).build();
        var completed = com.techmap.roadmap.entity.NodeProgressTracking.builder().allocationId("a")
                .roadmapVersionId("published-version").userId("student").nodeId("node-1")
                .trackingStatus(com.techmap.roadmap.enums.ENodeStatus.DONE).build();
        when(mongo.findById("class-a", Classroom.class)).thenReturn(classroom);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        when(allocations.learningInventory(allocation)).thenReturn(List.of(activity("assignment", Instant.now().plusSeconds(3600))));
        when(versions.getCurrent("roadmap")).thenReturn(published);
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.NodeProgressTracking.class))).thenReturn(List.of(completed));
        when(mongo.find(any(Query.class), eq(AssignmentSubmission.class))).thenReturn(List.of());

        var result = service.dashboard("class-a", "teacher");

        assertThat(result.studentCount()).isEqualTo(1);
        assertThat(result.progress()).satisfies(progress -> {
            assertThat(progress.completed()).isEqualTo(1);
            assertThat(progress.total()).isEqualTo(2);
            assertThat(progress.status()).isEqualTo("AVAILABLE");
        });
        assertThat(result.roadmaps()).singleElement().satisfies(roadmap -> {
            assertThat(roadmap.title()).isEqualTo("Published");
            assertThat(roadmap.completed()).isEqualTo(1);
            assertThat(roadmap.total()).isEqualTo(2);
        });
        assertThat(result.upcomingDeadlines()).singleElement().satisfies(deadline -> {
            assertThat(deadline.submittedStudents()).isZero();
            assertThat(deadline.assignedStudents()).isEqualTo(1);
        });
    }

    @Test
    void classDashboardDeniesNonOwner() {
        var classroom = classroom("class-a");
        classroom.setOwnerId("other-teacher");
        when(mongo.findById("class-a", Classroom.class)).thenReturn(classroom);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.dashboard("class-a", "teacher"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
    }

    @Test
    void studentDetailReturnsClassScopedEmptyStateForCurrentRosterMember() {
        var classroom = classroom("class-a");
        classroom.setOwnerId("teacher");
        when(mongo.findById("class-a", Classroom.class)).thenReturn(classroom);

        var result = service.studentDetail("class-a", "student", "teacher");

        assertThat(result.studentName()).isEqualTo("Student");
        assertThat(result.roadmaps()).isEmpty();
        assertThat(result.submissions()).isEmpty();
        assertThat(result.activityHistory()).isEmpty();
    }

    @Test
    void studentDetailDeniesNonRosterStudent() {
        var classroom = classroom("class-a");
        classroom.setOwnerId("teacher");
        when(mongo.findById("class-a", Classroom.class)).thenReturn(classroom);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.studentDetail("class-a", "outside-student", "teacher"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
    }

    private static Classroom classroom(String id) {
        var classroom = new Classroom();
        classroom.setId(id);
        classroom.setName(id);
        classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.EPOCH)));
        return classroom;
    }

    private static ClassRoadmapAllocation allocation(String id, String classId) {
        return ClassRoadmapAllocation.builder().id(id).classId(classId).roadmapId("roadmap").build();
    }

    private static ClassRoadmapAllocationDtos.AllocationActivity activity(String logicalId, Instant dueAt) {
        return new ClassRoadmapAllocationDtos.AllocationActivity(logicalId, null, "node", AssetType.ASSIGNMENT,
                "assignment", logicalId, true, null, dueAt);
    }
}
