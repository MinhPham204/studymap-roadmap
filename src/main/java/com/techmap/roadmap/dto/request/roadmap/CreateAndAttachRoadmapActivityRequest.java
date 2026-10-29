package com.techmap.roadmap.dto.request.roadmap;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record CreateAndAttachRoadmapActivityRequest(
        @NotNull RoadmapActivityAttachment.AssetType assetType,
        @NotNull RoadmapActivityAttachment.Scope scope,
        String nodeId,
        Integer position,
        @Valid CreateQuizRequest quiz,
        @Valid CreateAssignmentRequest assignment,
        @Valid FlashcardDtos.CreateSetRequest flashcard) {
}
