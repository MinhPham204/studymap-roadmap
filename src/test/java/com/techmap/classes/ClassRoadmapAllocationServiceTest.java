package com.techmap.classes;

import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ClassRoadmapAllocationServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final RoadMapRepository roadmaps = mock(RoadMapRepository.class);
    private final RoadmapVersionService versions = mock(RoadmapVersionService.class);
    private final ClassRoadmapAllocationService service = new ClassRoadmapAllocationService(mongo, roadmaps, versions);

    @Test void learningProgressReturnsOnlyCurrentAllocationItemsAndEvidenceForAuthenticatedLearner() {
        Classroom classroom = classroom();
        classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.now())));
        var allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap").build();
        var node = new com.techmap.roadmap.entity.Node();
        node.setNodeId("node-a"); node.setLabel("Topic A"); node.setContent("Read this lesson");
        node.setNodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE);
        var resource = com.techmap.roadmap.entity.ResourceNode.builder().resourceId("published-resource")
                .title("Notes").required(true).build();
        node.setResources(List.of(resource));
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        when(mongo.findById("allocation", ClassRoadmapAllocation.class)).thenReturn(allocation);
        when(mongo.findOne(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(allocation);
        var attachments = List.of(
                com.techmap.roadmap.entity.RoadmapActivityAttachment.builder().logicalActivityId("quiz-logical").nodeId("node-a")
                        .assetId("quiz-asset").assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ).build(),
                com.techmap.roadmap.entity.RoadmapActivityAttachment.builder().logicalActivityId("assignment-logical").nodeId("node-a")
                        .assetId("assignment-asset").assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.ASSIGNMENT).build(),
                com.techmap.roadmap.entity.RoadmapActivityAttachment.builder().logicalActivityId("flashcard-logical").nodeId("node-a")
                        .assetId("flashcard-asset").assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.FLASHCARD).build());
        var decorative = new com.techmap.roadmap.entity.Node();
        decorative.setNodeId("decoration"); decorative.setNodeType(com.techmap.roadmap.enums.ENodeType.NO_TOPIC_NODE);
        decorative.setContent("Decorative text");
        when(versions.getCurrent("roadmap")).thenReturn(com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").nodes(List.of(node, decorative)).attachments(attachments).build());
        var quiz = com.techmap.learning.entity.Quiz.builder().title("Quiz").build(); quiz.setId("quiz-asset");
        var assignment = com.techmap.learning.entity.Assignment.builder().title("Assignment").build(); assignment.setId("assignment-asset");
        var flashcard = com.techmap.learning.entity.FlashcardSet.builder().title("Flashcards").build(); flashcard.setId("flashcard-asset");
        when(mongo.findById("quiz-asset", com.techmap.learning.entity.Quiz.class)).thenReturn(quiz);
        when(mongo.findById("assignment-asset", com.techmap.learning.entity.Assignment.class)).thenReturn(assignment);
        when(mongo.findById("flashcard-asset", com.techmap.learning.entity.FlashcardSet.class)).thenReturn(flashcard);
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.Quiz.class))).thenReturn(List.of(quiz));
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.Assignment.class))).thenReturn(List.of(assignment));
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.FlashcardSet.class))).thenReturn(List.of(flashcard));
        when(mongo.find(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(ClassResourcePlacement.class))).thenReturn(List.of());
        var completedContent = new com.techmap.roadmap.entity.ResourceStudyState();
        completedContent.setUserId("student"); completedContent.setAllocationId("allocation");
        completedContent.setRoadmapId("roadmap"); completedContent.setNodeId("node-a");
        completedContent.setResourceId("__node_content__"); completedContent.setCompletedAt(Instant.now());
        completedContent.setContentRevision(com.techmap.roadmap.service.impl.ResourceStudyService.contentRevisionFor(
                "__node_content__", "CONTENT", "Read this lesson"));
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.ResourceStudyState.class))).thenReturn(List.of(completedContent));
        var nodeTracking = com.techmap.roadmap.entity.NodeProgressTracking.builder().nodeId("node-a").roadmapId("roadmap")
                .userId("student").allocationId("allocation").trackingStatus(com.techmap.roadmap.enums.ENodeStatus.DONE).build();
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.NodeProgressTracking.class))).thenReturn(List.of(nodeTracking));
        var quizAttempt = com.techmap.learning.entity.QuizAttempt.builder().assetId("quiz-asset").logicalActivityId("quiz-logical")
                .roadmapId("roadmap").studentId("student").submittedAt(java.time.LocalDateTime.now())
                .gradingStatus("SUBMITTED").creditConsumed(true).isPassed(true).build();
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.QuizAttempt.class))).thenReturn(List.of(quizAttempt));
        var assignmentSubmission = com.techmap.learning.entity.AssignmentSubmission.builder().assignmentId("assignment-asset")
                .logicalActivityId("assignment-logical").roadmapId("roadmap").studentId("student")
                .submissionRound(1).submittedAt(new java.util.Date(1_000)).build();
        var latestDraft = com.techmap.learning.entity.AssignmentSubmission.builder().assignmentId("assignment-asset")
                .logicalActivityId("assignment-logical").roadmapId("roadmap").studentId("student")
                .submissionRound(2).submittedAt(null).build();
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.AssignmentSubmission.class))).thenReturn(List.of(assignmentSubmission, latestDraft));
        var flashcardSession = com.techmap.learning.entity.FlashcardStudySession.builder().setId("flashcard-asset")
                .logicalActivityId("flashcard-logical").roadmapId("roadmap").studentId("student")
                .status(com.techmap.learning.entity.FlashcardStudySession.Status.COMPLETED)
                .completedAt(java.time.LocalDateTime.now()).build();
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.FlashcardStudySession.class))).thenReturn(List.of(flashcardSession));

        var result = service.learningProgress("class", "allocation", "student");

        assertThat(result.allocationId()).isEqualTo("allocation");
        assertThat(result.nodes()).containsExactly(new ClassRoadmapAllocationDtos.NodeProgressItem("node-a", "DONE"));
        assertThat(result.items()).contains(
                new ClassRoadmapAllocationDtos.ItemProgressItem("CONTENT", "node-a", "__node_content__", null, "DONE", true),
                new ClassRoadmapAllocationDtos.ItemProgressItem("PUBLISHED_RESOURCE", "node-a", "published-resource", null, "TO_LEARN", true),
                new ClassRoadmapAllocationDtos.ItemProgressItem("QUIZ", "node-a", "quiz-asset", "quiz-logical", "DONE", false),
                new ClassRoadmapAllocationDtos.ItemProgressItem("ASSIGNMENT", "node-a", "assignment-asset", "assignment-logical", "IN_PROGRESS", false),
                new ClassRoadmapAllocationDtos.ItemProgressItem("FLASHCARD", "node-a", "flashcard-asset", "flashcard-logical", "DONE", false));
        var stateQuery = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(stateQuery.capture(), eq(com.techmap.roadmap.entity.ResourceStudyState.class));
        assertThat(stateQuery.getValue().getQueryObject()).containsEntry("userId", "student").containsEntry("allocationId", "allocation")
                .containsEntry("roadmapId", "roadmap");
        verify(mongo, times(1)).find(any(Query.class), eq(com.techmap.learning.entity.Quiz.class));
        verify(mongo, times(1)).find(any(Query.class), eq(com.techmap.learning.entity.Assignment.class));
        verify(mongo, times(1)).find(any(Query.class), eq(com.techmap.learning.entity.FlashcardSet.class));
        verify(mongo, never()).findById("quiz-asset", com.techmap.learning.entity.Quiz.class);
        verify(mongo, never()).updateFirst(any(Query.class), any(org.springframework.data.mongodb.core.query.Update.class),
                eq(com.techmap.roadmap.entity.ResourceStudyState.class));
        verify(mongo, never()).upsert(any(Query.class), any(org.springframework.data.mongodb.core.query.Update.class),
                eq(com.techmap.roadmap.entity.ResourceStudyState.class));
    }

    @Test void learningProgressIgnoresHistoricalContentRevisionRegardlessOfRecordOrder() {
        Classroom classroom = classroom();
        classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.now())));
        var allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap").build();
        var node = new com.techmap.roadmap.entity.Node();
        node.setNodeId("node-a"); node.setContent("Current lesson");
        node.setNodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE);
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        when(mongo.findById("allocation", ClassRoadmapAllocation.class)).thenReturn(allocation);
        when(mongo.findOne(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(allocation);
        when(versions.getCurrent("roadmap")).thenReturn(com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").nodes(List.of(node)).attachments(List.of()).build());
        when(mongo.find(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(ClassResourcePlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(NodeProgressTracking.class))).thenReturn(List.of());
        var current = new com.techmap.roadmap.entity.ResourceStudyState();
        current.setResourceId("__node_content__"); current.setNodeId("node-a"); current.setCompletedAt(Instant.now());
        current.setContentRevision(com.techmap.roadmap.service.impl.ResourceStudyService.contentRevisionFor(
                "__node_content__", "CONTENT", "Current lesson"));
        var historical = new com.techmap.roadmap.entity.ResourceStudyState();
        historical.setResourceId("__node_content__"); historical.setNodeId("node-a"); historical.setOpenedAt(Instant.now());
        historical.setContentRevision(com.techmap.roadmap.service.impl.ResourceStudyService.contentRevisionFor(
                "__node_content__", "CONTENT", "Old lesson"));
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.ResourceStudyState.class)))
                .thenReturn(List.of(current, historical));

        var result = service.learningProgress("class", "allocation", "student");

        assertThat(result.items()).containsExactly(new ClassRoadmapAllocationDtos.ItemProgressItem(
                "CONTENT", "node-a", "__node_content__", null, "DONE", true));
    }

    @Test void learningProgressProjectsStaleEvidenceCompletedNodeAsIncompleteWithoutWriting() {
        Classroom classroom = classroom();
        classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.now())));
        var allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap").build();
        var node = new com.techmap.roadmap.entity.Node();
        node.setNodeId("node-a"); node.setContent("Current lesson");
        node.setNodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE);
        var staleDone = NodeProgressTracking.builder().nodeId("node-a").trackingStatus(com.techmap.roadmap.enums.ENodeStatus.DONE)
                .completionSource("LEARNING_EVIDENCE").build();
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        when(mongo.findById("allocation", ClassRoadmapAllocation.class)).thenReturn(allocation);
        when(mongo.findOne(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(allocation);
        when(versions.getCurrent("roadmap")).thenReturn(com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").nodes(List.of(node)).attachments(List.of()).build());
        when(mongo.find(any(Query.class), eq(NodeProgressTracking.class))).thenReturn(List.of(staleDone));
        when(mongo.find(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(ClassResourcePlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.ResourceStudyState.class))).thenReturn(List.of());

        var result = service.learningProgress("class", "allocation", "student");

        assertThat(result.nodes()).containsExactly(new ClassRoadmapAllocationDtos.NodeProgressItem("node-a", "IN_PROGRESS"));
        assertThat(result.items()).containsExactly(new ClassRoadmapAllocationDtos.ItemProgressItem(
                "CONTENT", "node-a", "__node_content__", null, "TO_LEARN", true));
        verify(mongo, never()).save(any(NodeProgressTracking.class));
    }

    @Test void learningProgressDeniesTeacherAndNonMemberWithoutReturningAllocationData() {
        var allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap").build();
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom());
        when(mongo.findById("allocation", ClassRoadmapAllocation.class)).thenReturn(allocation);
        when(mongo.findOne(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(allocation);
        assertThatThrownBy(() -> service.learningProgress("class", "allocation", "teacher"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        when(mongo.findById("class", Classroom.class)).thenReturn(new Classroom());
        assertThatThrownBy(() -> service.learningProgress("class", "allocation", "outside-student"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verifyNoInteractions(versions);
    }

    @Test void teacherLearningProgressRequiresOwnerAndCurrentAllocationAudience() {
        Classroom classroom = classroom();
        classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.now(), "enrollment-1")));
        var allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap").build();
        var node = new com.techmap.roadmap.entity.Node();
        node.setNodeId("node"); node.setNodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE);
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        when(mongo.findById("allocation", ClassRoadmapAllocation.class)).thenReturn(allocation);
        when(mongo.findOne(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(allocation);
        when(versions.getCurrent("roadmap")).thenReturn(com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").nodes(List.of(node)).attachments(List.of()).build());
        when(mongo.find(any(Query.class), eq(ClassLearningItemConfig.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(ClassResourcePlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(NodeProgressTracking.class))).thenReturn(List.of());
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.ResourceStudyState.class))).thenReturn(List.of());

        var result = service.teacherLearningProgress("class", "allocation", "student", "teacher");

        assertThat(result.nodes()).containsExactly(new ClassRoadmapAllocationDtos.NodeProgressItem("node", "PENDING"));
        assertThatThrownBy(() -> service.teacherLearningProgress("class", "allocation", "student", "other"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThatThrownBy(() -> service.teacherLearningProgress("class", "allocation", "outside-student", "teacher"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
    }

    @Test void personalLearningProgressUsesCurrentPublishedRevisionAndPersonalScope() {
        var roadmap = RoadMap.builder().ownerId("owner").scope(com.techmap.roadmap.enums.EAccessStatusRoadmap.PUBLIC)
                .permissions(List.of()).build();
        roadmap.setId("roadmap");
        when(roadmaps.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(roadmap));
        var node = new com.techmap.roadmap.entity.Node();
        node.setNodeId("node-a"); node.setContent("Current personal lesson");
        when(versions.getCurrent("roadmap")).thenReturn(com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").nodes(List.of(node)).attachments(List.of()).build());
        when(mongo.find(any(Query.class), eq(NodeProgressTracking.class))).thenReturn(List.of(
                NodeProgressTracking.builder().nodeId("node-a").trackingStatus(com.techmap.roadmap.enums.ENodeStatus.DONE).build()));
        var old = new com.techmap.roadmap.entity.ResourceStudyState();
        old.setNodeId("node-a"); old.setResourceId("__node_content__"); old.setOpenedAt(Instant.now());
        old.setContentRevision(com.techmap.roadmap.service.impl.ResourceStudyService.contentRevisionFor(
                "__node_content__", "CONTENT", "Previous personal lesson"));
        var current = new com.techmap.roadmap.entity.ResourceStudyState();
        current.setNodeId("node-a"); current.setResourceId("__node_content__"); current.setCompletedAt(Instant.now());
        current.setContentRevision(com.techmap.roadmap.service.impl.ResourceStudyService.contentRevisionFor(
                "__node_content__", "CONTENT", "Current personal lesson"));
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.ResourceStudyState.class))).thenReturn(List.of(old, current));

        var result = service.personalLearningProgress("roadmap", "student");

        assertThat(result.allocationId()).isNull();
        assertThat(result.nodes()).containsExactly(new ClassRoadmapAllocationDtos.NodeProgressItem("node-a", "DONE"));
        assertThat(result.items()).containsExactly(new ClassRoadmapAllocationDtos.ItemProgressItem(
                "CONTENT", "node-a", "__node_content__", null, "DONE", true));
        var stateQuery = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(stateQuery.capture(), eq(com.techmap.roadmap.entity.ResourceStudyState.class));
        assertThat(stateQuery.getValue().getQueryObject()).containsEntry("allocationId", null).containsEntry("roadmapId", "roadmap");
        verify(mongo, never()).updateFirst(any(Query.class), any(org.springframework.data.mongodb.core.query.Update.class),
                eq(com.techmap.roadmap.entity.ResourceStudyState.class));
        verify(mongo, never()).upsert(any(Query.class), any(org.springframework.data.mongodb.core.query.Update.class),
                eq(com.techmap.roadmap.entity.ResourceStudyState.class));
    }

    @Test void personalLearningProgressRejectsRoadmapsWithoutAccess() {
        var roadmap = RoadMap.builder().ownerId("owner").scope(com.techmap.roadmap.enums.EAccessStatusRoadmap.GROUP)
                .permissions(List.of()).build();
        roadmap.setId("roadmap");
        when(roadmaps.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(roadmap));

        assertThatThrownBy(() -> service.personalLearningProgress("roadmap", "student"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verifyNoInteractions(versions);
    }

    private void source() {
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom());
        RoadMap roadmap = RoadMap.builder().ownerId("teacher").permissions(List.of()).build(); roadmap.setId("roadmap");
        when(roadmaps.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(roadmap));
        when(versions.getCurrent("roadmap")).thenReturn(com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").attachments(List.of(com.techmap.roadmap.entity.RoadmapActivityAttachment.builder()
                        .logicalActivityId("activity").assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ)
                        .assetId("quiz").build())).build());
        when(mongo.findById("quiz", com.techmap.learning.entity.Quiz.class)).thenReturn(
                com.techmap.learning.entity.Quiz.builder().visible(false).build());
        var sourceQuiz = com.techmap.learning.entity.Quiz.builder().visible(false).build(); sourceQuiz.setId("quiz");
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.Quiz.class))).thenReturn(List.of(sourceQuiz));
        when(mongo.insert(any(ClassRoadmapAllocation.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test void createPersistsGroupAndPublishedActivityRequirements() {
        source();
        ClassGroup group = new ClassGroup(); group.setId("group"); group.setClassId("class");
        when(mongo.findById("group", ClassGroup.class)).thenReturn(group);
        var requirement = new ClassRoadmapAllocationDtos.ActivityRequirement("activity",
                com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ, "quiz", true);
        var result = service.create("class", new ClassRoadmapAllocationDtos.CreateRequest("roadmap", "group", List.of(requirement)), "teacher");
        assertThat(result.groupId()).isEqualTo("group");
        assertThat(result.requirements()).containsExactly(requirement);
        assertThat(result.roadmapVersionId()).isNull();
    }

    @Test void learnerInventoryIncludesPrivateQuizCopiesPlacedInTheirAllocation() {
        var allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap").build();
        var placement = ClassActivityPlacement.builder().id("placement").allocationId("allocation")
                .logicalActivityId("class-quiz").roadmapId("roadmap").scope(
                        com.techmap.roadmap.entity.RoadmapActivityAttachment.Scope.NODE)
                .nodeId("java-foundations").assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ)
                .assetId("private-copy").active(true).build();
        var privateCopy = com.techmap.learning.entity.Quiz.builder().title("New Quiz 2")
                .visible(false).libraryListed(false).build();
        privateCopy.setId("private-copy");
        when(versions.getCurrent("roadmap")).thenReturn(com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").attachments(List.of()).build());
        when(mongo.find(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(List.of(placement));
        when(mongo.findById("private-copy", com.techmap.learning.entity.Quiz.class)).thenReturn(privateCopy);
        when(mongo.find(any(Query.class), eq(com.techmap.learning.entity.Quiz.class))).thenReturn(List.of(privateCopy));

        var items = service.learningInventory(allocation);

        assertThat(items).hasSize(1);
        assertThat(items.getFirst().title()).isEqualTo("New Quiz 2");
        assertThat(items.getFirst().placementId()).isEqualTo("placement");
        assertThat(items.getFirst().logicalActivityId()).isEqualTo("class-quiz");
        assertThat(items.getFirst().nodeId()).isEqualTo("java-foundations");
    }

    @Test void missingPublishedForeignGroupAndMismatchedContentCannotCreateAllocation() {
        source();
        ClassGroup foreign = new ClassGroup(); foreign.setClassId("other-class");
        when(mongo.findById("foreign", ClassGroup.class)).thenReturn(foreign);
        assertThatThrownBy(() -> service.create("class", new ClassRoadmapAllocationDtos.CreateRequest("roadmap", "foreign", null), "teacher"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        var mismatched = new ClassRoadmapAllocationDtos.ActivityRequirement("activity",
                com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ, "other-quiz", true);
        assertThatThrownBy(() -> service.create("class", new ClassRoadmapAllocationDtos.CreateRequest("roadmap", null, List.of(mismatched)), "teacher"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        when(versions.getCurrent("roadmap")).thenThrow(new com.techmap.shared.exception.AppException(
                com.techmap.shared.exception.ErrorCode.ROADMAP_VERSION_NOT_FOUND));
        assertThatThrownBy(() -> service.create("class", "roadmap", "teacher")).isInstanceOf(com.techmap.shared.exception.AppException.class);
        verify(mongo, never()).insert(any(ClassRoadmapAllocation.class));
    }

    @Test void otherTeacherAndInaccessibleRoadmapCannotBeAssigned() {
        source();
        assertThatThrownBy(() -> service.create("class", "roadmap", "other-teacher")).isInstanceOf(com.techmap.shared.exception.AppException.class);
        RoadMap foreign = RoadMap.builder().ownerId("other-teacher").permissions(List.of()).build();
        when(roadmaps.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(foreign));
        assertThatThrownBy(() -> service.create("class", "roadmap", "teacher")).isInstanceOf(com.techmap.shared.exception.AppException.class);
        verify(mongo, never()).insert(any(ClassRoadmapAllocation.class));
    }

    @Test void ownerCanAssignToTheWholeClass() {
        source();
        var result = service.create("class", "roadmap", "teacher");
        assertThat(result.roadmapId()).isEqualTo("roadmap");
        assertThat(result.groupId()).isNull();
        assertThat(result.assignedBy()).isEqualTo("teacher");
    }

    @Test void sharedEditOrViewPermissionCannotAssignToOwnClassOrGroup() {
        source();
        ClassGroup group = new ClassGroup(); group.setId("group"); group.setClassId("class");
        when(mongo.findById("group", ClassGroup.class)).thenReturn(group);
        for (var permission : List.of(ERoadMapPermission.EDIT, ERoadMapPermission.VIEW, ERoadMapPermission.OWNER)) {
            RoadMap shared = RoadMap.builder().ownerId("other-teacher").permissions(List.of(
                    RoadMapAccessPermission.builder().userId("teacher").permission(permission).build())).build();
            when(roadmaps.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(shared));
            for (String groupId : java.util.Arrays.asList(null, "group")) {
                assertThatThrownBy(() -> service.create("class",
                        new ClassRoadmapAllocationDtos.CreateRequest("roadmap", groupId, null), "teacher"))
                        .isInstanceOfSatisfying(com.techmap.shared.exception.AppException.class, error -> assertThat(error.getErrorCode())
                                .isEqualTo(com.techmap.shared.exception.ErrorCode.CANNOT_ACCESS_RESOURCE));
            }
        }
        verify(mongo, never()).insert(any(ClassRoadmapAllocation.class));
    }

    @Test void roadmapOwnerCannotAssignToAnotherTeachersClass() {
        source();
        var classroom = classroom();
        classroom.setOwnerId("class-teacher");
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        assertThatThrownBy(() -> service.create("class", "roadmap", "teacher"))
                .isInstanceOfSatisfying(com.techmap.shared.exception.AppException.class, error -> assertThat(error.getErrorCode())
                        .isEqualTo(com.techmap.shared.exception.ErrorCode.FORBIDDEN));
        verify(mongo, never()).insert(any(ClassRoadmapAllocation.class));
    }

    @Test void existingAllocationOfANonOwnerClassTeacherStaysReadableAndManageable() {
        source();
        var classroom = classroom();
        classroom.setStudents(List.of(new Classroom.Student("learner", "Learner", Instant.now())));
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        // "teacher" owns the class but not the roadmap: the allocation predates the owner-only rule.
        RoadMap foreign = RoadMap.builder().ownerId("other-teacher").permissions(List.of()).build();
        when(roadmaps.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(foreign));
        var allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap")
                .assignedBy("teacher").build();
        when(mongo.findOne(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(allocation);
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(allocation));
        when(mongo.findById("allocation", ClassRoadmapAllocation.class)).thenReturn(allocation);
        when(mongo.findAndModify(any(Query.class), any(org.springframework.data.mongodb.core.query.Update.class),
                any(org.springframework.data.mongodb.core.FindAndModifyOptions.class), eq(ClassRoadmapAllocation.class)))
                .thenReturn(allocation);

        assertThat(service.getPublished("class", "allocation", "learner").allocation().allocationId()).isEqualTo("allocation");
        assertThat(service.list("class", "teacher")).hasSize(1);
        var deadline = Instant.now().plusSeconds(86_400);
        assertThat(service.setSchedule("class", "allocation",
                new ClassRoadmapAllocationDtos.ScheduleRequest(null, deadline, null, null), "teacher").allocationId())
                .isEqualTo("allocation");
        verify(roadmaps, never()).findByIdAndIsDeletedFalse(any());
    }

    @Test void listAndPublishedReadHideGroupAllocationFromOtherClassStudents() {
        var classroom = classroom();
        classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.now())));
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        var groupAllocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap").groupId("group").build();
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(groupAllocation));
        when(mongo.findOne(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(groupAllocation);
        assertThat(service.list("class", "student")).isEmpty();
        assertThat(service.list("class", "teacher")).hasSize(1);
        assertThatThrownBy(() -> service.getPublished("class", "allocation", "student")).isInstanceOf(com.techmap.shared.exception.AppException.class);
        verifyNoInteractions(versions);
    }

    @Test void changingRequirementsCannotSubstituteTheClassOrRepeatLogicalActivities() {
        source();
        var allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap").build();
        when(mongo.findById("allocation", ClassRoadmapAllocation.class)).thenReturn(allocation);
        when(mongo.find(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(List.of());
        var requirement = new ClassRoadmapAllocationDtos.ActivityRequirement("activity",
                com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ, "quiz", true);
        assertThatThrownBy(() -> service.setRequirements("other-class", "allocation", List.of(requirement), "teacher"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThatThrownBy(() -> service.setRequirements("class", "allocation", List.of(requirement, requirement), "teacher"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verify(mongo, never()).findAndModify(any(Query.class), any(org.springframework.data.mongodb.core.query.Update.class),
                any(org.springframework.data.mongodb.core.FindAndModifyOptions.class), eq(ClassRoadmapAllocation.class));
    }

    @Test void repeatedAssetRequiresTheExactPositionAndReturnsItsOwnNode() {
        source();
        Classroom classroom = classroom(); classroom.setStudents(List.of(new Classroom.Student("student", "Student", Instant.now())));
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        var allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class").roadmapId("roadmap").build();
        when(mongo.findById("allocation", ClassRoadmapAllocation.class)).thenReturn(allocation);
        when(versions.getCurrent("roadmap")).thenReturn(com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").attachments(List.of("one", "two").stream().map(position -> com.techmap.roadmap.entity.RoadmapActivityAttachment.builder()
                        .logicalActivityId(position).nodeId("node-" + position).assetId("quiz")
                        .assetType(com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ).build()).toList()).build());
        assertThat(service.requireLearnerActivity("allocation", "one", com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ, "quiz", "student").nodeId()).isEqualTo("node-one");
        assertThat(service.requireLearnerActivity("allocation", "two", com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ, "quiz", "student").nodeId()).isEqualTo("node-two");
        assertThatThrownBy(() -> service.requireLearnerActivity("allocation", com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ, "quiz", "student"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThatThrownBy(() -> service.requireLearnerActivity("allocation", "wrong", com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType.QUIZ, "quiz", "student"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
    }

    @Test
    void sharedRoadmapsKeepEachAllocationAndUsePublishedMetadataOnly() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        var classroom = classroom();
        classroom.setName("Algorithms class");
        classroom.setStudents(List.of(new Classroom.Student("learner", "Learner", Instant.now())));
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of(classroom));
        when(mongo.find(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(List.of(
                ClassRoadmapAllocation.builder().id("allocation-1").classId("class").roadmapId("roadmap").build(),
                ClassRoadmapAllocation.builder().id("allocation-2").classId("class").roadmapId("roadmap").build(),
                ClassRoadmapAllocation.builder().id("unpublished").classId("class").roadmapId("draft-only").build()));
        var source = RoadMap.builder().name("Private draft name").ownerId("teacher").build();
        source.setId("roadmap");
        when(mongo.find(any(Query.class), eq(RoadMap.class))).thenReturn(List.of(source));
        var versions = mock(RoadmapVersionService.class);
        when(versions.getCurrent("roadmap")).thenReturn(
                com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                        .roadmapId("roadmap").name("Published Algorithms").build());
        var service = new ClassRoadmapAllocationService(mongo, mock(RoadMapRepository.class), versions);

        var rows = service.listSharedRoadmaps("learner", "Algorithms");

        assertThat(rows).extracting(com.techmap.roadmap.dto.response.roadmap.RoadmapResponse::getAllocationId)
                .containsExactly("allocation-1", "allocation-2");
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.getName()).isEqualTo("Published Algorithms");
            assertThat(row.getClassId()).isEqualTo("class");
            assertThat(row.getClassName()).isEqualTo("Algorithms class");
            assertThat(row.getNodes()).isEmpty();
        });
        var query = org.mockito.ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(Classroom.class));
        assertThat(query.getValue().getQueryObject().get("students.userId")).isEqualTo("learner");
        verify(mongo).find(query.capture(), eq(RoadMap.class));
        assertThat(query.getValue().getQueryObject().get("is_deleted")).isEqualTo(false);
        verify(versions).getCurrent("roadmap");
        assertThat(service.listSharedRoadmaps("learner", "Private draft")).isEmpty();
        assertThat(service.listSharedRoadmaps("learner", ".*")).isEmpty();
        when(versions.getCurrent("roadmap")).thenThrow(new com.techmap.shared.exception.AppException(com.techmap.shared.exception.ErrorCode.ROADMAP_VERSION_NOT_FOUND));
        assertThat(service.listSharedRoadmaps("learner", null)).hasSize(2).allSatisfy(row -> {
            assertThat(row.getPublishedAvailable()).isFalse();
            assertThat(row.getName()).isEqualTo("Assigned roadmap");
            assertThat(row.getDescription()).doesNotContain("Private draft");
        });
    }

    @Test
    void sharedRoadmapsDisappearWhenLearnerHasNoCurrentMembership() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.find(any(Query.class), eq(Classroom.class))).thenReturn(List.of());
        var service = new ClassRoadmapAllocationService(mongo, mock(RoadMapRepository.class), mock(RoadmapVersionService.class));
        assertThat(service.listSharedRoadmaps("removed-learner", null)).isEmpty();
        verify(mongo, never()).find(any(Query.class), eq(ClassRoadmapAllocation.class));
    }
    @Test
    void createStoresRoadmapScopedAllocationsWithoutPinningVersion() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        RoadMapRepository roadmaps = mock(RoadMapRepository.class);
        RoadmapVersionService versions = mock(RoadmapVersionService.class);
        Classroom classroom = classroom();
        RoadMap roadmap = RoadMap.builder().ownerId("teacher").permissions(List.of()).build();
        roadmap.setId("roadmap");
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        when(roadmaps.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(roadmap));
        when(versions.getCurrent("roadmap")).thenReturn(com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder().roadmapId("roadmap").build());
        when(mongo.insert(any(ClassRoadmapAllocation.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ClassRoadmapAllocationService service = new ClassRoadmapAllocationService(mongo, roadmaps, versions);
        var first = service.create("class", "roadmap", "teacher");
        var second = service.create("class", "roadmap", "teacher");

        assertThat(first.allocationId()).isNotEqualTo(second.allocationId());
        var captor = org.mockito.ArgumentCaptor.forClass(ClassRoadmapAllocation.class);
        verify(mongo, times(2)).insert(captor.capture());
        assertThat(captor.getAllValues()).allSatisfy(allocation -> {
            assertThat(allocation.getRoadmapVersionId()).isNull();
            assertThat(allocation.getVersionHistory()).isEmpty();
        });
        verify(versions, never()).getLatest("roadmap");
    }

    @Test
    void classViewResolvesCurrentPublishedRoadmapEvenWhenAllocationHasLegacyVersionPin() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        RoadMapRepository roadmaps = mock(RoadMapRepository.class);
        RoadmapVersionService versions = mock(RoadmapVersionService.class);
        Classroom classroom = classroom();
        classroom.setStudents(List.of(new Classroom.Student("learner", "Learner", Instant.now())));
        ClassRoadmapAllocation allocation = ClassRoadmapAllocation.builder().id("allocation").classId("class")
                .roadmapId("roadmap").roadmapVersionId("legacy-v1").build();
        var current = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").publishEventId("publish-event-2").name("Current").build();
        when(mongo.findById("class", Classroom.class)).thenReturn(classroom);
        when(mongo.findOne(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(allocation);
        when(versions.getCurrent("roadmap")).thenReturn(current);

        ClassRoadmapAllocationService service = new ClassRoadmapAllocationService(mongo, roadmaps, versions);
        var response = service.getPublished("class", "allocation", "learner");

        assertThat(response.published()).isSameAs(current);
        assertThat(response.allocation().roadmapVersionId()).isEqualTo("legacy-v1");
        verify(versions).getCurrent("roadmap");
        verify(versions, never()).getVersion("roadmap", "legacy-v1");
    }

    @Test
    void twoClassAllocationsResolveTheSameCurrentPublishedRoadmapAndOutsiderIsDenied() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        RoadMapRepository roadmaps = mock(RoadMapRepository.class);
        RoadmapVersionService versions = mock(RoadmapVersionService.class);
        Classroom classOne = classroom();
        classOne.setId("class-1");
        classOne.setStudents(List.of(new Classroom.Student("learner-1", "Learner 1", Instant.now())));
        Classroom classTwo = classroom();
        classTwo.setId("class-2");
        classTwo.setStudents(List.of(new Classroom.Student("learner-2", "Learner 2", Instant.now())));
        ClassRoadmapAllocation allocationOne = ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap").build();
        ClassRoadmapAllocation allocationTwo = ClassRoadmapAllocation.builder().id("allocation-2").classId("class-2").roadmapId("roadmap").build();
        var current = com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse.builder()
                .roadmapId("roadmap").publishEventId("publish-event-current").name("Current after publish").build();
        when(mongo.findById("class-1", Classroom.class)).thenReturn(classOne);
        when(mongo.findById("class-2", Classroom.class)).thenReturn(classTwo);
        when(mongo.findOne(any(Query.class), eq(ClassRoadmapAllocation.class))).thenReturn(allocationOne, allocationTwo, allocationTwo);
        when(versions.getCurrent("roadmap")).thenReturn(current, current);
        ClassRoadmapAllocationService service = new ClassRoadmapAllocationService(mongo, roadmaps, versions);

        assertThat(service.getPublished("class-1", "allocation-1", "learner-1").published()).isSameAs(current);
        assertThat(service.getPublished("class-2", "allocation-2", "learner-2").published()).isSameAs(current);
        assertThatThrownBy(() -> service.getPublished("class-2", "allocation-2", "outsider"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verify(versions, times(2)).getCurrent("roadmap");
    }

    private static Classroom classroom() {
        Classroom classroom = new Classroom();
        classroom.setId("class"); classroom.setOwnerId("teacher"); classroom.setStudents(List.of());
        return classroom;
    }

}
