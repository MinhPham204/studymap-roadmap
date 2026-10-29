package com.techmap.roadmap.service.impl;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.QuizService;
import com.techmap.roadmap.dto.request.roadmap.AttachRoadmapActivityRequest;
import com.techmap.roadmap.dto.request.roadmap.CreateAndAttachRoadmapActivityRequest;
import com.techmap.roadmap.dto.response.roadmap.CreatedRoadmapActivityResponse;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RoadmapActivityCreationService {
    private final QuizService quizzes;
    private final IAssignmentService assignments;
    private final FlashcardService flashcards;
    private final RoadmapDraftService drafts;

    @Transactional(transactionManager = "mongoTransactionManager")
    public CreatedRoadmapActivityResponse createAndAttach(String roadmapId,
            CreateAndAttachRoadmapActivityRequest request, String actorId) {
        validatePayload(request);
        String assetId;
        String title;
        switch (request.assetType()) {
            case QUIZ -> {
                CreateQuizRequest input = request.quiz();
                var created = quizzes.createQuiz(new CreateQuizRequest(input.getTitle(), input.getDescription(),
                        roadmapId, null, false, input.getStartDate(), input.getEndDate(),
                        input.getDurationMinutes(), input.getMaxAttempts()), actorId);
                assetId = created.getId();
                title = created.getTitle();
            }
            case ASSIGNMENT -> {
                CreateAssignmentRequest input = request.assignment();
                var created = assignments.createAssignment(roadmapId, new CreateAssignmentRequest(input.title(),
                        input.description(), input.type(), false, input.startDate(), input.endDate(), null));
                assetId = created.getId();
                title = created.getTitle();
            }
            case FLASHCARD -> {
                FlashcardDtos.CreateSetRequest input = request.flashcard();
                input.setRoadmapId(roadmapId);
                input.setNodeId(null);
                input.setVisible(false);
                var created = flashcards.createSet(input, actorId);
                assetId = created.getId();
                title = created.getTitle();
            }
            default -> throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }

        var draft = drafts.attachActivity(roadmapId, new AttachRoadmapActivityRequest(request.scope(),
                request.scope() == RoadmapActivityAttachment.Scope.NODE ? request.nodeId() : null,
                request.assetType(), assetId, request.position()), actorId);
        return new CreatedRoadmapActivityResponse(request.assetType().name(), assetId, title, draft);
    }

    private void validatePayload(CreateAndAttachRoadmapActivityRequest request) {
        if (request == null || request.assetType() == null || request.scope() == null
                || (request.scope() == RoadmapActivityAttachment.Scope.NODE
                && (request.nodeId() == null || request.nodeId().isBlank()))
                || (request.scope() == RoadmapActivityAttachment.Scope.ROADMAP && request.nodeId() != null)) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        boolean quiz = request.quiz() != null;
        boolean assignment = request.assignment() != null;
        boolean flashcard = request.flashcard() != null;
        boolean exactPayload = switch (request.assetType()) {
            case QUIZ -> quiz && !assignment && !flashcard;
            case ASSIGNMENT -> !quiz && assignment && !flashcard;
            case FLASHCARD -> !quiz && !assignment && flashcard;
        };
        if (!exactPayload || (request.assignment() != null && request.assignment().allocationId() != null)) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
    }
}
