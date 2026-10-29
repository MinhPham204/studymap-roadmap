package com.techmap.roadmap.service.impl;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.dto.response.assignment.AssignmentResponse;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.QuizService;
import com.techmap.roadmap.dto.request.roadmap.CreateAndAttachRoadmapActivityRequest;
import com.techmap.roadmap.dto.request.roadmap.AttachRoadmapActivityRequest;
import com.techmap.roadmap.dto.response.roadmap.RoadmapDraftResponse;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import org.junit.jupiter.api.Test;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RoadmapActivityCreationServiceTest {
    private final QuizService quizzes = mock(QuizService.class);
    private final IAssignmentService assignments = mock(IAssignmentService.class);
    private final FlashcardService flashcards = mock(FlashcardService.class);
    private final RoadmapDraftService drafts = mock(RoadmapDraftService.class);
    private final RoadmapActivityCreationService service = new RoadmapActivityCreationService(quizzes, assignments,
            flashcards, drafts);

    @Test
    void createsAssignmentWithoutClassAllocationAndAttachesItToSelectedDraftNode() {
        when(assignments.createAssignment(eq("roadmap-1"), any())).thenReturn(AssignmentResponse.builder()
                .id("assignment-1").title("Practice").build());
        when(drafts.attachActivity(eq("roadmap-1"), any(), eq("teacher-1"))).thenReturn(mock(RoadmapDraftResponse.class));
        var request = new CreateAndAttachRoadmapActivityRequest(RoadmapActivityAttachment.AssetType.ASSIGNMENT,
                RoadmapActivityAttachment.Scope.NODE, "node-1", 2, null,
                new CreateAssignmentRequest("Practice", "Description", EAssignmentType.TEXT_SUBMISSION, false,
                        new Date(1000), new Date(2000), null), null);

        var result = service.createAndAttach("roadmap-1", request, "teacher-1");

        assertThat(result.assetId()).isEqualTo("assignment-1");
        var attached = org.mockito.ArgumentCaptor.forClass(AttachRoadmapActivityRequest.class);
        verify(drafts).attachActivity(eq("roadmap-1"), attached.capture(), eq("teacher-1"));
        assertThat(attached.getValue().scope()).isEqualTo(RoadmapActivityAttachment.Scope.NODE);
        assertThat(attached.getValue().nodeId()).isEqualTo("node-1");
        assertThat(attached.getValue().assetId()).isEqualTo("assignment-1");
        verify(assignments).createAssignment(eq("roadmap-1"), argThat(value -> value.allocationId() == null && !value.visible()));
    }

    @Test
    void createsFlashcardSetAsHiddenLibraryAssetBeforeDraftAttachment() {
        when(flashcards.createSet(any(), eq("teacher-1"))).thenAnswer(invocation -> {
            FlashcardDtos.CreateSetRequest created = invocation.getArgument(0);
            assertThat(created.getRoadmapId()).isEqualTo("roadmap-1");
            assertThat(created.getNodeId()).isNull();
            assertThat(created.getVisible()).isFalse();
            return FlashcardDtos.SetResponse.builder().id("flashcard-1").title("Vocabulary").build();
        });
        when(drafts.attachActivity(eq("roadmap-1"), any(), eq("teacher-1"))).thenReturn(mock(RoadmapDraftResponse.class));
        FlashcardDtos.CreateSetRequest content = FlashcardDtos.CreateSetRequest.builder().title("Vocabulary")
                .description("Unit terms").visible(true).build();
        var request = new CreateAndAttachRoadmapActivityRequest(RoadmapActivityAttachment.AssetType.FLASHCARD,
                RoadmapActivityAttachment.Scope.ROADMAP, null, 0, null, null, content);

        var result = service.createAndAttach("roadmap-1", request, "teacher-1");

        assertThat(result.assetId()).isEqualTo("flashcard-1");
        verify(drafts).attachActivity(eq("roadmap-1"), argThat(value ->
                value.assetType() == RoadmapActivityAttachment.AssetType.FLASHCARD && value.assetId().equals("flashcard-1")),
                eq("teacher-1"));
    }
}
