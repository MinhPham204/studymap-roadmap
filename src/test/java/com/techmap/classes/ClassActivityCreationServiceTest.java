package com.techmap.classes;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.dto.response.assignment.AssignmentResponse;
import com.techmap.learning.dto.request.DuplicateContentRequest;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.QuizService;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ClassActivityCreationServiceTest {
    @Mock QuizService quizzes;
    @Mock IAssignmentService assignments;
    @Mock FlashcardService flashcards;
    @Mock ClassActivityPlacementService placements;
    @Mock ClassRoadmapAllocationService allocations;
    @Mock RoadmapVersionService versions;
    @InjectMocks ClassActivityCreationService service;

    private void allowNode() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().roadmapId("roadmap-1")
                .nodes(List.of(Node.builder().nodeId("node-1").label("Topic").build())).build());
        when(placements.findCreateReplay(any(), any(), any(), any(), any(), any())).thenReturn(null);
        when(placements.placeCreated(eq("class-1"), eq("allocation-1"), any(), eq("teacher-1"), any()))
                .thenAnswer(invocation -> ClassActivityPlacement.builder().assetId("new-asset").build());
    }

    @Test
    void createsAndPlacesQuizAssignmentAndFlashcardAtTheSelectedPublishedNode() {
        allowNode();
        when(quizzes.createDraftQuiz(any(), eq("teacher-1"))).thenReturn(QuizDetailResponse.builder().id("new-asset").build());
        when(assignments.createClassAssignment(any())).thenReturn(AssignmentResponse.builder().id("new-asset").build());
        when(flashcards.createSet(any(FlashcardDtos.CreateSetRequest.class), eq("teacher-1")))
                .thenReturn(FlashcardDtos.SetResponse.builder().id("new-asset").build());

        for (var type : RoadmapActivityAttachment.AssetType.values()) {
            var result = service.createAndPlace("class-1", "allocation-1", new CreateClassActivityRequest(
                    "request-" + type, type, "node-1", "Activity", "Description",
                    type == RoadmapActivityAttachment.AssetType.ASSIGNMENT ? EAssignmentType.TEXT_SUBMISSION : null,
                    null, null), "teacher-1");
            assertThat(result.getAssetId()).isEqualTo("new-asset");
        }
        verify(placements, times(3)).placeCreated(eq("class-1"), eq("allocation-1"), any(), eq("teacher-1"), any());
    }

    @Test
    void createsRoadmapQuizWithoutRequiringOrPassingNode() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().nodes(List.of()).build());
        when(placements.findCreateReplay(any(), any(), any(), any(), any(), any())).thenReturn(null);
        when(quizzes.createDraftQuiz(any(), eq("teacher-1"))).thenReturn(QuizDetailResponse.builder().id("new-asset").build());
        when(placements.placeCreated(eq("class-1"), eq("allocation-1"), any(), eq("teacher-1"), any()))
                .thenAnswer(invocation -> ClassActivityPlacement.builder().assetId("new-asset").build());

        service.createAndPlace("class-1", "allocation-1", new CreateClassActivityRequest("request-roadmap-quiz",
                RoadmapActivityAttachment.AssetType.QUIZ, RoadmapActivityAttachment.Scope.ROADMAP,
                null, "Roadmap quiz", null, null, null, null, 70), "teacher-1");

        var placement = org.mockito.ArgumentCaptor.forClass(ClassActivityPlacementRequest.class);
        verify(placements).placeCreated(eq("class-1"), eq("allocation-1"), placement.capture(), eq("teacher-1"), any());
        assertThat(placement.getValue().scope()).isEqualTo(RoadmapActivityAttachment.Scope.ROADMAP);
        assertThat(placement.getValue().nodeId()).isNull();
    }

    @Test
    void rejectsAssignmentAtNodeScope() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().nodes(List.of(Node.builder().nodeId("node-1").build())).build());
        assertThatThrownBy(() -> service.createAndPlace("class-1", "allocation-1", new CreateClassActivityRequest(
                "request-node-assignment", RoadmapActivityAttachment.AssetType.ASSIGNMENT,
                RoadmapActivityAttachment.Scope.NODE, "node-1", "Assignment", null, EAssignmentType.TEXT_SUBMISSION,
                null, null, null), "teacher-1")).isInstanceOf(AppException.class);
        verifyNoInteractions(quizzes, assignments, flashcards, placements);
    }

    @Test
    void makesAndPlacesAnIndependentQuizCopyFromLibrary() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().nodes(List.of(Node.builder().nodeId("node-1").build())).build());
        when(placements.findCreateReplay(any(), any(), any(), any(), any(), any())).thenReturn(null);
        when(quizzes.duplicateQuiz(eq("source-quiz"), any(DuplicateContentRequest.class), eq("teacher-1")))
                .thenReturn(QuizDetailResponse.builder().id("copied-quiz").build());
        when(placements.placeCreated(eq("class-1"), eq("allocation-1"), any(), eq("teacher-1"), any()))
                .thenAnswer(invocation -> ClassActivityPlacement.builder().assetId("copied-quiz").build());

        var created = service.placeFromLibrary("class-1", "allocation-1", new ClassActivityLibraryRequest(
                "library-request", RoadmapActivityAttachment.AssetType.QUIZ, RoadmapActivityAttachment.Scope.NODE,
                "node-1", "source-quiz", "Quiz copy"), "teacher-1");

        assertThat(created.getAssetId()).isEqualTo("copied-quiz");
        verify(quizzes).duplicateQuiz(eq("source-quiz"), eq(new DuplicateContentRequest("Quiz copy", "library-request")), eq("teacher-1"));
        verify(placements).placeCreated(eq("class-1"), eq("allocation-1"), argThat(input ->
                input.assetId().equals("copied-quiz") && input.nodeId().equals("node-1")), eq("teacher-1"), any());
    }

    @Test
    void makesIndependentLibraryCopiesForEverySupportedActivityType() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().nodes(List.of()).build());
        when(placements.findCreateReplay(any(), any(), any(), any(), any(), any())).thenReturn(null);
        when(quizzes.duplicateQuiz(any(), any(), eq("teacher-1"))).thenReturn(QuizDetailResponse.builder().id("quiz-copy").build());
        when(assignments.duplicateAssignment(any(), any())).thenReturn(AssignmentResponse.builder().id("assignment-copy").build());
        when(flashcards.duplicateSet(any(), any(), eq("teacher-1"))).thenReturn(FlashcardDtos.SetResponse.builder().id("flashcard-copy").build());
        when(placements.placeCreated(eq("class-1"), eq("allocation-1"), any(), eq("teacher-1"), any()))
                .thenAnswer(invocation -> ClassActivityPlacement.builder().assetId(invocation.<ClassActivityPlacementRequest>getArgument(2).assetId()).build());

        for (var type : RoadmapActivityAttachment.AssetType.values()) {
            var request = new ClassActivityLibraryRequest("library-" + type, type,
                    RoadmapActivityAttachment.Scope.ROADMAP, null, "source-" + type, "Copy " + type);
            service.placeFromLibrary("class-1", "allocation-1", request, "teacher-1");
        }

        verify(quizzes).duplicateQuiz(eq("source-QUIZ"), any(DuplicateContentRequest.class), eq("teacher-1"));
        verify(assignments).duplicateAssignment(eq("source-ASSIGNMENT"), any(DuplicateContentRequest.class));
        verify(flashcards).duplicateSet(eq("source-FLASHCARD"), any(FlashcardDtos.DuplicateSetRequest.class), eq("teacher-1"));
        verify(placements, times(3)).placeCreated(eq("class-1"), eq("allocation-1"), any(), eq("teacher-1"), any());
    }

    @Test
    void returnsIdempotentReplayWithoutCreatingAnotherAsset() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().nodes(List.of(Node.builder().nodeId("node-1").build())).build());
        var existing = ClassActivityPlacement.builder().assetId("existing-asset").build();
        when(placements.findCreateReplay(eq("allocation-1"), eq("request-1"), eq(RoadmapActivityAttachment.AssetType.QUIZ),
                eq("node-1"), eq("teacher-1"), any())).thenReturn(existing);

        var result = service.createAndPlace("class-1", "allocation-1", new CreateClassActivityRequest(
                "request-1", RoadmapActivityAttachment.AssetType.QUIZ, "node-1", "Quiz", null, null, null, null), "teacher-1");

        assertThat(result).isSameAs(existing);
        verifyNoInteractions(quizzes, assignments, flashcards);
    }

    @Test
    void rejectsNodeOutsidePublishedAndDoesNotCreateActivity() {
        when(allocations.requireTeacherAllocation("allocation-1", "teacher-1"))
                .thenReturn(ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
        when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder().nodes(List.of()).build());

        assertThatThrownBy(() -> service.createAndPlace("class-1", "allocation-1", new CreateClassActivityRequest(
                "request-1", RoadmapActivityAttachment.AssetType.QUIZ, "removed-node", "Quiz", null, null, null, null), "teacher-1"))
                .isInstanceOf(AppException.class);
        verifyNoInteractions(quizzes, assignments, flashcards, placements);
    }
}
