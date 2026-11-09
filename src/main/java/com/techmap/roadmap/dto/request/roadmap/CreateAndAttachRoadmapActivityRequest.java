package com.techmap.roadmap.dto.request.roadmap;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.CreateQuestionRequest;
import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

public record CreateAndAttachRoadmapActivityRequest(
        @NotBlank @Size(max = 100) String requestId,
        @NotNull RoadmapActivityAttachment.AssetType assetType,
        @NotNull RoadmapActivityAttachment.Scope scope,
        String nodeId,
        Integer position,
        @Valid CreateQuizRequest quiz,
        @Valid CreateAssignmentRequest assignment,
        @Valid FlashcardDtos.CreateSetRequest flashcard,
        @Valid List<CreateQuestionRequest> initialQuestions,
        @Valid List<FlashcardDtos.CardRequest> initialCards) {

    public CreateAndAttachRoadmapActivityRequest(String requestId, RoadmapActivityAttachment.AssetType assetType,
            RoadmapActivityAttachment.Scope scope, String nodeId, Integer position, CreateQuizRequest quiz,
            CreateAssignmentRequest assignment, FlashcardDtos.CreateSetRequest flashcard,
            List<CreateQuestionRequest> initialQuestions) {
        this(requestId, assetType, scope, nodeId, position, quiz, assignment, flashcard, initialQuestions, null);
    }
}
