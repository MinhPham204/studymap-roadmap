package com.techmap.classes;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.dto.request.DuplicateContentRequest;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.QuizService;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.security.MessageDigest;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
public class ClassActivityCreationService {
    private final QuizService quizzes;
    private final IAssignmentService assignments;
    private final FlashcardService flashcards;
    private final ClassActivityPlacementService placements;
    private final ClassRoadmapAllocationService allocations;
    private final RoadmapVersionService versions;

    @Transactional(transactionManager = "mongoTransactionManager")
    public ClassActivityPlacement createAndPlace(String classId, String allocationId,
            CreateClassActivityRequest request, String teacherId) {
        if (request == null || request.assetType() == null
                || request.title() == null || request.title().isBlank() || request.requestId() == null
                || request.requestId().isBlank()) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
        if (!classId.equals(allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        var published = versions.getCurrent(allocation.getRoadmapId());
        RoadmapActivityAttachment.Scope scope = request.scope() == null
                ? (request.assetType() == RoadmapActivityAttachment.AssetType.QUIZ
                    ? RoadmapActivityAttachment.Scope.NODE : RoadmapActivityAttachment.Scope.ROADMAP)
                : request.scope();
        boolean nodeScoped = scope == RoadmapActivityAttachment.Scope.NODE;
        if ((nodeScoped && request.assetType() != RoadmapActivityAttachment.AssetType.QUIZ)
                || (!nodeScoped && scope != RoadmapActivityAttachment.Scope.ROADMAP)
                || (nodeScoped && (request.nodeId() == null || request.nodeId().isBlank()))
                || (request.scope() == RoadmapActivityAttachment.Scope.ROADMAP && request.nodeId() != null))
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        if (nodeScoped && (published.nodes() == null || published.nodes().stream()
                .noneMatch(node -> request.nodeId().equals(node.getNodeId()))))
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        String nodeId = nodeScoped ? request.nodeId() : null;
        String fingerprint = fingerprint(request);
        ClassActivityPlacement replay = placements.findCreateReplay(allocationId, request.requestId(),
                request.assetType(), nodeId, teacherId, fingerprint);
        if (replay != null) return replay;

        String assetId;
        switch (request.assetType()) {
            case QUIZ -> {
                var created = quizzes.createDraftQuiz(CreateQuizRequest.builder().title(request.title().trim())
                        .description(request.description()).visible(false).durationMinutes(request.durationMinutes())
                        .passingScore(request.passingScore()).maxAttempts(request.maxAttempts()).build(), teacherId);
                assetId = created.getId();
            }
            case ASSIGNMENT -> {
                if (request.assignmentType() == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
                var created = assignments.createClassAssignment(
                        new CreateAssignmentRequest(request.title().trim(), request.description(), request.assignmentType(),
                                false, null, null, allocationId));
                assetId = created.getId();
            }
            case FLASHCARD -> {
                var input = FlashcardDtos.CreateSetRequest.builder().title(request.title().trim())
                        .description(request.description())
                        .nodeId(null).visible(false).build();
                assetId = flashcards.createSet(input, teacherId).getId();
            }
            default -> throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        return placements.placeCreated(classId, allocationId, new ClassActivityPlacementRequest(request.requestId(),
                scope,
                nodeId, request.assetType(), assetId, 0), teacherId, fingerprint);
    }

    @Transactional(transactionManager = "mongoTransactionManager")
    public ClassActivityPlacement placeFromLibrary(String classId, String allocationId,
            ClassActivityLibraryRequest request, String teacherId) {
        if (request == null || request.assetType() == null || request.scope() == null
                || request.sourceAssetId() == null || request.sourceAssetId().isBlank()
                || request.title() == null || request.title().isBlank()
                || request.requestId() == null || request.requestId().isBlank())
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
        if (!classId.equals(allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        boolean nodeScoped = request.scope() == RoadmapActivityAttachment.Scope.NODE;
        if ((nodeScoped && request.assetType() != RoadmapActivityAttachment.AssetType.QUIZ)
                || (request.scope() != RoadmapActivityAttachment.Scope.NODE
                    && request.scope() != RoadmapActivityAttachment.Scope.ROADMAP)
                || (nodeScoped && (request.nodeId() == null || request.nodeId().isBlank()))
                || (!nodeScoped && request.nodeId() != null))
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        var published = versions.getCurrent(allocation.getRoadmapId());
        if (nodeScoped && (published.nodes() == null || published.nodes().stream()
                .noneMatch(node -> request.nodeId().equals(node.getNodeId()))))
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);

        String fingerprint = fingerprint(request);
        ClassActivityPlacement replay = placements.findCreateReplay(allocationId, request.requestId(),
                request.assetType(), request.nodeId(), teacherId, fingerprint);
        if (replay != null) return replay;

        String copiedAssetId;
        switch (request.assetType()) {
            case QUIZ -> copiedAssetId = quizzes.duplicateQuiz(request.sourceAssetId(),
                    new DuplicateContentRequest(request.title().trim(), request.requestId()), teacherId).getId();
            case ASSIGNMENT -> copiedAssetId = assignments.duplicateAssignment(request.sourceAssetId(),
                    new DuplicateContentRequest(request.title().trim(), request.requestId())).getId();
            case FLASHCARD -> copiedAssetId = flashcards.duplicateSet(request.sourceAssetId(),
                    new FlashcardDtos.DuplicateSetRequest(request.title().trim(), request.requestId()), teacherId).getId();
            default -> throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        return placements.placeCreated(classId, allocationId, new ClassActivityPlacementRequest(request.requestId(),
                request.scope(), nodeScoped ? request.nodeId() : null, request.assetType(), copiedAssetId, 0),
                teacherId, fingerprint);
    }

    private String fingerprint(Object request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(request.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
    }
}
