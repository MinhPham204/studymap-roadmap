package com.techmap.classes;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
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
                || (request.assetType() == RoadmapActivityAttachment.AssetType.QUIZ
                    && (request.nodeId() == null || request.nodeId().isBlank()))
                || request.title() == null || request.title().isBlank() || request.requestId() == null
                || request.requestId().isBlank()) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        ClassRoadmapAllocation allocation = allocations.requireTeacherAllocation(allocationId, teacherId);
        if (!classId.equals(allocation.getClassId())) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        var published = versions.getCurrent(allocation.getRoadmapId());
        boolean nodeScoped = request.assetType() == RoadmapActivityAttachment.AssetType.QUIZ;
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
                var created = quizzes.createQuiz(new CreateQuizRequest(request.title().trim(), request.description(),
                        allocation.getRoadmapId(), nodeId, false, null, null,
                        request.durationMinutes(), request.maxAttempts()), teacherId);
                assetId = created.getId();
            }
            case ASSIGNMENT -> {
                if (request.assignmentType() == null) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
                var created = assignments.createAssignment(allocation.getRoadmapId(),
                        new CreateAssignmentRequest(request.title().trim(), request.description(), request.assignmentType(),
                                false, null, null, null));
                assetId = created.getId();
            }
            case FLASHCARD -> {
                var input = FlashcardDtos.CreateSetRequest.builder().title(request.title().trim())
                        .description(request.description()).roadmapId(allocation.getRoadmapId())
                        .nodeId(null).visible(false).build();
                assetId = flashcards.createSet(input, teacherId).getId();
            }
            default -> throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
        return placements.placeCreated(classId, allocationId, new ClassActivityPlacementRequest(request.requestId(),
                nodeScoped ? RoadmapActivityAttachment.Scope.NODE : RoadmapActivityAttachment.Scope.ROADMAP,
                nodeId, request.assetType(), assetId, 0), teacherId, fingerprint);
    }

    private String fingerprint(CreateClassActivityRequest request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(request.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
    }
}
