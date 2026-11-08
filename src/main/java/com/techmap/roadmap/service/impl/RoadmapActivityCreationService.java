package com.techmap.roadmap.service.impl;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.QuizService;
import com.techmap.learning.service.QuestionService;
import com.techmap.learning.dto.request.BatchCreateQuestionsRequest;
import com.techmap.roadmap.dto.request.roadmap.AttachRoadmapActivityRequest;
import com.techmap.roadmap.dto.request.roadmap.CreateAndAttachRoadmapActivityRequest;
import com.techmap.roadmap.dto.response.roadmap.CreatedRoadmapActivityResponse;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapDraftActivityCreation;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RoadmapActivityCreationService {
    private final QuizService quizzes;
    private final QuestionService questions;
    private final IAssignmentService assignments;
    private final FlashcardService flashcards;
    private final RoadmapDraftService drafts;
    private final MongoTemplate mongo;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    @Transactional(transactionManager = "mongoTransactionManager")
    public CreatedRoadmapActivityResponse createAndAttach(String roadmapId,
            CreateAndAttachRoadmapActivityRequest request, String actorId) {
        validatePayload(request);
        String requestKey = UUID.nameUUIDFromBytes((roadmapId + ":" + actorId + ":" + request.requestId())
                .getBytes(StandardCharsets.UTF_8)).toString();
        String fingerprint = fingerprint(request);
        RoadmapDraftActivityCreation previous = mongo.findById(requestKey, RoadmapDraftActivityCreation.class);
        if (previous != null) return replay(previous, fingerprint, roadmapId);
        String assetId;
        String title;
        String createdAt;
        switch (request.assetType()) {
            case QUIZ -> {
                CreateQuizRequest input = request.quiz();
                var created = quizzes.createDraftQuiz(new CreateQuizRequest(input.getTitle(), input.getDescription(),
                        null, null, false, input.getStartDate(), input.getEndDate(),
                        input.getDurationMinutes(), input.getMaxAttempts()), actorId);
                questions.batchCreateQuestions(created.getId(), new BatchCreateQuestionsRequest(request.initialQuestions()), actorId);
                assetId = created.getId();
                title = created.getTitle();
                createdAt = created.getCreatedAt() == null ? null : created.getCreatedAt().toString();
            }
            case ASSIGNMENT -> {
                CreateAssignmentRequest input = request.assignment();
                var created = assignments.createAssignment(roadmapId, new CreateAssignmentRequest(input.title(),
                        input.description(), input.type(), false, null, null, null, input.fileUrl()));
                assetId = created.getId();
                title = created.getTitle();
                createdAt = created.getCreatedDate() == null ? null : created.getCreatedDate().toInstant().toString();
            }
            case FLASHCARD -> {
                FlashcardDtos.CreateSetRequest input = request.flashcard();
                input.setRoadmapId(roadmapId);
                input.setNodeId(null);
                input.setVisible(false);
                var created = flashcards.createSetWithInitialCards(input, request.initialCards(), actorId);
                assetId = created.getId();
                title = created.getTitle();
                createdAt = created.getCreatedAt() == null ? null : created.getCreatedAt().toString();
            }
            default -> throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }

        var draft = drafts.attachActivity(roadmapId, new AttachRoadmapActivityRequest(request.scope(),
                request.scope() == RoadmapActivityAttachment.Scope.NODE ? request.nodeId() : null,
                request.assetType(), assetId, request.position()), actorId);
        mongo.insert(RoadmapDraftActivityCreation.builder().id(requestKey).roadmapId(roadmapId).actorId(actorId)
                .requestId(request.requestId()).fingerprint(fingerprint).assetType(request.assetType().name())
                .assetId(assetId).title(title).createdAt(Instant.now()).build());
        return new CreatedRoadmapActivityResponse(request.assetType().name(), assetId, title, createdAt, draft);
    }

    @Transactional(transactionManager = "mongoTransactionManager")
    public CreatedRoadmapActivityResponse createAndReplaceDraftQuiz(String roadmapId, String logicalActivityId,
            com.techmap.roadmap.dto.request.roadmap.CreateAndReplaceDraftQuizRequest request, String actorId) {
        if (request == null || logicalActivityId == null || logicalActivityId.isBlank()
                || request.quiz() == null || request.questions() == null || request.questions().isEmpty()) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        String requestKey = UUID.nameUUIDFromBytes((roadmapId + ":" + actorId + ":replace:" + logicalActivityId + ":" + request.requestId())
                .getBytes(StandardCharsets.UTF_8)).toString();
        String fingerprint = fingerprint(request);
        RoadmapDraftActivityCreation previous = mongo.findById(requestKey, RoadmapDraftActivityCreation.class);
        if (previous != null) {
            if (!previous.getFingerprint().equals(fingerprint)) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
            return new CreatedRoadmapActivityResponse(previous.getAssetType(), previous.getAssetId(), previous.getTitle(),
                    previous.getCreatedAt() == null ? null : previous.getCreatedAt().toString(), drafts.getOrInitialize(roadmapId));
        }

        CreateQuizRequest input = request.quiz();
        var created = quizzes.createDraftQuiz(new CreateQuizRequest(input.getTitle(), input.getDescription(),
                null, null, false, input.getStartDate(), input.getEndDate(), input.getDurationMinutes(), input.getMaxAttempts()), actorId);
        questions.batchCreateQuestions(created.getId(), new BatchCreateQuestionsRequest(request.questions()), actorId);
        var draft = drafts.replaceActivity(roadmapId, logicalActivityId,
                new com.techmap.roadmap.dto.request.roadmap.ReplaceDraftActivityRequest(request.expectedAssetId(),
                        RoadmapActivityAttachment.AssetType.QUIZ, created.getId(), request.expectedCheckpointId(),
                        request.expectedCheckpointSequence(), request.expectedNodeId()), actorId);
        String createdAt = created.getCreatedAt() == null ? null : created.getCreatedAt().toString();
        mongo.insert(RoadmapDraftActivityCreation.builder().id(requestKey).roadmapId(roadmapId).actorId(actorId)
                .requestId(request.requestId()).fingerprint(fingerprint).assetType("QUIZ")
                .assetId(created.getId()).title(created.getTitle()).createdAt(Instant.now()).build());
        return new CreatedRoadmapActivityResponse("QUIZ", created.getId(), created.getTitle(), createdAt, draft);
    }

    private CreatedRoadmapActivityResponse replay(RoadmapDraftActivityCreation previous, String fingerprint, String roadmapId) {
        if (!previous.getFingerprint().equals(fingerprint)) throw new AppException(ErrorCode.DRAFT_PUBLISHED_CONFLICT);
        return new CreatedRoadmapActivityResponse(previous.getAssetType(), previous.getAssetId(), previous.getTitle(),
                previous.getCreatedAt() == null ? null : previous.getCreatedAt().toString(), drafts.getOrInitialize(roadmapId));
    }

    private String fingerprint(CreateAndAttachRoadmapActivityRequest request) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(objectMapper.writeValueAsBytes(request));
            return HexFormat.of().formatHex(bytes);
        } catch (Exception error) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
    }

    private String fingerprint(Object request) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(objectMapper.writeValueAsBytes(request));
            return HexFormat.of().formatHex(bytes);
        } catch (Exception error) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
    }

    private void validatePayload(CreateAndAttachRoadmapActivityRequest request) {
        if (request == null || request.assetType() == null || request.scope() == null
                || request.requestId() == null || request.requestId().isBlank() || request.requestId().length() > 100
                || (request.scope() == RoadmapActivityAttachment.Scope.NODE
                    ? request.assetType() != RoadmapActivityAttachment.AssetType.QUIZ
                        || request.nodeId() == null || request.nodeId().isBlank()
                    : request.nodeId() != null)) {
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
        boolean quizQuestionsValid = request.initialQuestions() != null && !request.initialQuestions().isEmpty();
        boolean noQuizQuestions = request.initialQuestions() == null || request.initialQuestions().isEmpty();
        boolean flashcardCardsValid = request.initialCards() != null && !request.initialCards().isEmpty()
                && request.initialCards().stream().allMatch(card -> card != null
                    && org.springframework.util.StringUtils.hasText(card.getFrontContent())
                    && org.springframework.util.StringUtils.hasText(card.getBackContent()));
        boolean noFlashcardCards = request.initialCards() == null || request.initialCards().isEmpty();
        if (!exactPayload || (request.assetType() == RoadmapActivityAttachment.AssetType.QUIZ
                ? !quizQuestionsValid || !noFlashcardCards
                : !noQuizQuestions)
                || (request.assetType() == RoadmapActivityAttachment.AssetType.FLASHCARD ? !flashcardCardsValid : !noFlashcardCards)
                || (request.assignment() != null && (request.assignment().allocationId() != null
                    || request.assignment().description() == null || request.assignment().description().isBlank()))) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
    }
}
