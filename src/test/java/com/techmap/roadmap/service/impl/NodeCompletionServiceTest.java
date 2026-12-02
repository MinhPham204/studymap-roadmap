package com.techmap.roadmap.service.impl;

import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassLearningItemConfig;
import com.techmap.classes.ClassResourcePlacement;
import com.techmap.classes.ClassRoadmapAllocationDtos.AllocationActivity;
import com.techmap.roadmap.dto.response.roadmap.NodeTrackingResponse;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.entity.FlashcardStudySession;
import com.techmap.learning.entity.AssignmentSubmission;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.mapper.RoadmapMapper;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NodeCompletionServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final RoadMapRepository roadmaps = mock(RoadMapRepository.class);
    private final RoadmapUserNodeStatusRepository progress = mock(RoadmapUserNodeStatusRepository.class);
    private final RoadmapMapper mapper = mock(RoadmapMapper.class);
    private final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    private final ResourceStudyService study = mock(ResourceStudyService.class);
    private final NodeCompletionService service = new NodeCompletionService(mongo, roadmaps, progress, mapper, allocations, study);

    @BeforeEach
    void setUp() {
        ResourceNode resource = ResourceNode.builder().resourceId("required-pdf").fileId("file").title("PDF")
                .url("https://example.test/file").kind("PDF").purpose("LESSON").required(true).order(0).build();
        Node node = Node.builder().nodeId("node").content("<p>Lesson</p>").resources(List.of(resource)).build();
        when(mongo.findById("roadmap", RoadmapPublishedCurrent.class))
                .thenReturn(RoadmapPublishedCurrent.builder().roadmapId("roadmap").nodes(List.of(node)).build());
        RoadMap roadmap = new RoadMap();
        roadmap.setScope(EAccessStatusRoadmap.PUBLIC);
        when(roadmaps.findByIdAndIsDeletedFalse("roadmap")).thenReturn(Optional.of(roadmap));
        when(mapper.toNodeTrackingResponse(any())).thenAnswer(invocation -> {
            NodeProgressTracking value = invocation.getArgument(0);
            return NodeTrackingResponse.builder().nodeId(value.getNodeId()).trackingStatus(value.getTrackingStatus()).build();
        });
    }

    @Test
    void requiredPublishedQuizBlocksPersonalNodeUntilPassed() {
        var attachment = RoadmapActivityAttachment.builder().scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node")
                .assetType(AssetType.QUIZ).assetId("quiz").logicalActivityId("activity").build();
        var node = Node.builder().nodeId("node").content("<p>Lesson</p>").build();
        when(mongo.findById("roadmap", RoadmapPublishedCurrent.class)).thenReturn(
                RoadmapPublishedCurrent.builder().nodes(List.of(node)).attachments(List.of(attachment)).build());
        when(mongo.findById("quiz", Quiz.class)).thenReturn(Quiz.builder().knowledgeCheckRequired(true).build());
        when(study.get("roadmap", "node", ResourceStudyService.NODE_CONTENT, null, "student")).thenReturn(completedEvidence());
        assertThat(service.reconcile("roadmap", "node", null, "student").getTrackingStatus()).isEqualTo(ENodeStatus.PENDING);
        when(mongo.exists(any(org.springframework.data.mongodb.core.query.Query.class), eq(QuizAttempt.class))).thenReturn(true);
        assertThat(service.reconcile("roadmap", "node", null, "student").getTrackingStatus()).isEqualTo(ENodeStatus.DONE);
    }

    @Test
    void requiredPublishedFlashcardBlocksPersonalNodeUntilItsSessionIsComplete() {
        var attachment = RoadmapActivityAttachment.builder().scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node")
                .assetType(AssetType.FLASHCARD).assetId("set").logicalActivityId("activity").build();
        when(mongo.findById("roadmap", RoadmapPublishedCurrent.class)).thenReturn(
                RoadmapPublishedCurrent.builder().nodes(List.of(Node.builder().nodeId("node").build()))
                        .attachments(List.of(attachment)).build());
        when(mongo.findById("set", FlashcardSet.class)).thenReturn(FlashcardSet.builder().knowledgeCheckRequired(true).build());
        when(mongo.exists(any(org.springframework.data.mongodb.core.query.Query.class), eq(FlashcardStudySession.class)))
                .thenReturn(false, true);

        assertThat(service.reconcile("roadmap", "node", null, "student").getTrackingStatus()).isEqualTo(ENodeStatus.PENDING);
        assertThat(service.reconcile("roadmap", "node", null, "student").getTrackingStatus()).isEqualTo(ENodeStatus.DONE);
    }

    @Test
    void optionalResourceOverrideDoesNotBlockAllocationCompletion() {
        ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
        allocation.setId("allocation"); allocation.setClassId("class");
        when(allocations.requireLearnerAllocationForRoadmap("allocation", "roadmap", "student")).thenReturn(allocation);
        when(allocations.learningItems("class", "allocation", "student")).thenReturn(List.of());
        when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(ClassLearningItemConfig.class)))
                .thenReturn(List.of(new ClassLearningItemConfig("config", "allocation", "PUBLISHED_RESOURCE", "node", "required-pdf", null, false)));
        when(study.get("roadmap", "node", ResourceStudyService.NODE_CONTENT, "allocation", "student")).thenReturn(completedEvidence());
        assertThat(service.reconcile("roadmap", "node", "allocation", "student").getTrackingStatus()).isEqualTo(ENodeStatus.DONE);
        verify(study, never()).get("roadmap", "node", "required-pdf", "allocation", "student");
    }

    @Test
    void repeatedReconciliationKeepsEvidenceBasedDone() {
        when(study.get("roadmap", "node", ResourceStudyService.NODE_CONTENT, null, "student")).thenReturn(completedEvidence());
        when(study.get("roadmap", "node", "required-pdf", null, "student")).thenReturn(completedEvidence());
        var existing = NodeProgressTracking.builder().userId("student").roadmapId("roadmap").nodeId("node")
                .trackingStatus(ENodeStatus.DONE).completionSource("LEARNING_EVIDENCE").build();
        when(progress.findByUserIdAndRoadmapIdAndNodeIdAndAllocationIdIsNull("student", "roadmap", "node")).thenReturn(existing);
        assertThat(service.reconcile("roadmap", "node", null, "student").getTrackingStatus()).isEqualTo(ENodeStatus.DONE);
        verify(progress, never()).save(any());
    }

    @Test
    void requiredClassResourceUsesPlacementDefaultAndAllocationEvidence() {
        ClassRoadmapAllocation allocation = new ClassRoadmapAllocation(); allocation.setId("allocation"); allocation.setClassId("class");
        when(allocations.requireLearnerAllocationForRoadmap("allocation", "roadmap", "student")).thenReturn(allocation);
        when(allocations.learningItems("class", "allocation", "student")).thenReturn(List.of());
        when(mongo.find(any(org.springframework.data.mongodb.core.query.Query.class), eq(ClassResourcePlacement.class)))
                .thenReturn(List.of(ClassResourcePlacement.builder().id("placement").allocationId("allocation").nodeId("node")
                        .active(true).resource(ResourceNode.builder().required(true).build()).build()));
        when(study.get("roadmap", "node", ResourceStudyService.NODE_CONTENT, "allocation", "student")).thenReturn(completedEvidence());
        when(study.get("roadmap", "node", "required-pdf", "allocation", "student")).thenReturn(completedEvidence());
        assertThat(service.reconcile("roadmap", "node", "allocation", "student").getTrackingStatus()).isEqualTo(ENodeStatus.PENDING);
        when(study.get("roadmap", "node", "placement", "allocation", "student")).thenReturn(completedEvidence());
        assertThat(service.reconcile("roadmap", "node", "allocation", "student").getTrackingStatus()).isEqualTo(ENodeStatus.DONE);
    }

    @Test
    void contentAloneDoesNotMarkNodeDoneWhenRequiredResourceIsMissing() {
        when(study.get("roadmap", "node", ResourceStudyService.NODE_CONTENT, null, "student"))
                .thenReturn(completedEvidence());
        when(study.get("roadmap", "node", "required-pdf", null, "student")).thenReturn(null);

        NodeTrackingResponse result = service.reconcile("roadmap", "node", null, "student");

        assertThat(result.getTrackingStatus()).isEqualTo(ENodeStatus.PENDING);
        verify(progress, never()).save(any());
    }

    @Test
    void allRequiredContentAndResourcesPersistServerDerivedDone() {
        when(study.get("roadmap", "node", ResourceStudyService.NODE_CONTENT, null, "student"))
                .thenReturn(completedEvidence());
        when(study.get("roadmap", "node", "required-pdf", null, "student")).thenReturn(completedEvidence());

        NodeTrackingResponse result = service.reconcile("roadmap", "node", null, "student");

        assertThat(result.getTrackingStatus()).isEqualTo(ENodeStatus.DONE);
        verify(progress).save(argThat(value -> value.getTrackingStatus() == ENodeStatus.DONE
                && "LEARNING_EVIDENCE".equals(value.getCompletionSource())
                && value.getAllocationId() == null));
    }

    @Test
    void incompleteRequiredQuizBlocksNodeCompletion() {
        ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
        allocation.setId("allocation");
        allocation.setClassId("class");
        allocation.setRoadmapVersionId("version");
        when(allocations.requireLearnerAllocationForRoadmap("allocation", "roadmap", "student"))
                .thenReturn(allocation);
        when(allocations.learningItems("class", "allocation", "student")).thenReturn(List.of(
                new AllocationActivity("logical-quiz", null, "node", AssetType.QUIZ, "quiz", "Quiz", true, null, null)));
        when(study.get("roadmap", "node", ResourceStudyService.NODE_CONTENT, "allocation", "student"))
                .thenReturn(completedEvidence());
        when(study.get("roadmap", "node", "required-pdf", "allocation", "student"))
                .thenReturn(completedEvidence());
        when(mongo.exists(any(org.springframework.data.mongodb.core.query.Query.class), eq(com.techmap.learning.entity.QuizAttempt.class)))
                .thenReturn(false);

        NodeTrackingResponse result = service.reconcile("roadmap", "node", "allocation", "student");

        assertThat(result.getTrackingStatus()).isEqualTo(ENodeStatus.PENDING);
        verify(progress, never()).save(any());
    }

    @Test
    void completedRequiredQuizAllowsDoneWhenContentAndResourceAreAlsoComplete() {
        ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
        allocation.setId("allocation");
        allocation.setClassId("class");
        allocation.setRoadmapVersionId("version");
        when(allocations.requireLearnerAllocationForRoadmap("allocation", "roadmap", "student"))
                .thenReturn(allocation);
        when(allocations.learningItems("class", "allocation", "student")).thenReturn(List.of(
                new AllocationActivity("logical-quiz", null, "node", AssetType.QUIZ, "quiz", "Quiz", true, null, null)));
        when(study.get("roadmap", "node", ResourceStudyService.NODE_CONTENT, "allocation", "student"))
                .thenReturn(completedEvidence());
        when(study.get("roadmap", "node", "required-pdf", "allocation", "student"))
                .thenReturn(completedEvidence());
        when(mongo.exists(any(org.springframework.data.mongodb.core.query.Query.class), eq(com.techmap.learning.entity.QuizAttempt.class)))
                .thenReturn(true);

        NodeTrackingResponse result = service.reconcile("roadmap", "node", "allocation", "student");

        assertThat(result.getTrackingStatus()).isEqualTo(ENodeStatus.DONE);
        verify(mongo).exists(argThat(query -> {
            String scope = query.getQueryObject().toJson();
            return scope.contains("\"allocationId\": \"allocation\"")
                    && scope.contains("\"logicalActivityId\": \"logical-quiz\"")
                    && !scope.contains("roadmapVersionId");
        }), eq(com.techmap.learning.entity.QuizAttempt.class));
        verify(progress).save(argThat(value -> value.getTrackingStatus() == ENodeStatus.DONE
                && "allocation".equals(value.getAllocationId()) && "version".equals(value.getRoadmapVersionId())));
    }

    @Test
    void requiredAllocationAssignmentCompletesOnSubmissionWithoutMixingOtherScopes() {
        ClassRoadmapAllocation allocation = new ClassRoadmapAllocation();
        allocation.setId("allocation");
        allocation.setClassId("class");
        allocation.setRoadmapVersionId("version");
        when(allocations.requireLearnerAllocationForRoadmap("allocation", "roadmap", "student"))
                .thenReturn(allocation);
        when(allocations.learningItems("class", "allocation", "student")).thenReturn(List.of(
                new AllocationActivity("logical-assignment", null, "node", AssetType.ASSIGNMENT, "assignment", "Assignment", true, null, null)));
        when(study.get("roadmap", "node", ResourceStudyService.NODE_CONTENT, "allocation", "student"))
                .thenReturn(completedEvidence());
        when(study.get("roadmap", "node", "required-pdf", "allocation", "student"))
                .thenReturn(completedEvidence());
        AssignmentSubmission submitted = AssignmentSubmission.builder().assignmentId("assignment")
                .allocationId("allocation").roadmapId("roadmap").studentId("student")
                .logicalActivityId("logical-assignment").roadmapVersionId("version").submittedAt(new java.util.Date()).build();
        when(mongo.findOne(any(org.springframework.data.mongodb.core.query.Query.class), eq(AssignmentSubmission.class)))
                .thenReturn(null, submitted);

        assertThat(service.reconcile("roadmap", "node", "allocation", "student").getTrackingStatus()).isEqualTo(ENodeStatus.PENDING);
        assertThat(service.reconcile("roadmap", "node", "allocation", "student").getTrackingStatus()).isEqualTo(ENodeStatus.DONE);
        verify(mongo, never()).findOne(any(org.springframework.data.mongodb.core.query.Query.class), eq(FlashcardStudySession.class));
    }

    private ResourceStudyService.Evidence completedEvidence() {
        return new ResourceStudyService.Evidence(null, null, Instant.parse("2026-12-01T00:00:00Z"), null,
                null, null, 0, null, false, null, 0, 0, false, 0);
    }
}
