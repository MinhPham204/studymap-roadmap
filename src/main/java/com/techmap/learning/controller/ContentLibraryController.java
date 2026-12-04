package com.techmap.learning.controller;

import com.techmap.learning.entity.Assignment;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.service.QuizService;
import com.techmap.learning.service.QuestionService;
import com.techmap.learning.dto.request.CreateQuestionRequest;
import com.techmap.learning.dto.request.BatchCreateQuestionsRequest;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.dto.request.assignment.CreateAssignmentRequest;
import com.techmap.learning.dto.request.SaveContentCopyRequest;
import com.techmap.learning.enums.EAssignmentType;
import com.techmap.learning.enums.QuestionType;
import com.techmap.learning.entity.Option;
import com.techmap.learning.entity.Question;
import com.techmap.learning.repository.QuestionRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.repository.FlashcardSetRepository;
import com.techmap.learning.repository.impl.AssignmentRepository;
import com.techmap.learning.service.AssetDuplicateRequestService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.types.ObjectId;
import org.springframework.transaction.annotation.Transactional;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

@RestController
@RequiredArgsConstructor
@RequestMapping("api/v1/content-library")
@PreAuthorize("hasRole('TEACHER')")
public class ContentLibraryController {
    private final MongoTemplate mongo;
    private final QuizService quizzes;
    private final QuestionService questions;
    private final IAssignmentService assignments;
    private final FlashcardService flashcards;
    private final QuizRepository quizRepository;
    private final AssignmentRepository assignmentRepository;
    private final FlashcardSetRepository flashcardSetRepository;
    private final QuestionRepository questionRepository;
    private final AssetDuplicateRequestService duplicateRequests;
    private final ObjectMapper objectMapper;

    @PostMapping("/assets/copy")
    @Transactional(transactionManager = "mongoTransactionManager")
    public ApiResponse<LibraryAsset> saveCopy(@Valid @RequestBody SaveContentCopyRequest request) {
        String teacherId = AuthenticationUtil.getUserIdFromToken();
        validateCopyPayload(request);
        assertSourceOwnership(request.type(), request.sourceAssetId(), teacherId);
        String type = request.type().name();
        String payloadHash = payloadHash(request);
        var reservation = duplicateRequests.reserve(type, request.sourceAssetId(), teacherId,
                request.title().trim(), request.requestId(), payloadHash);
        if (reservation.isReplay()) {
            Object existing = mongo.findById(reservation.existingAssetId(), entityType(request.type()));
            if (existing == null || !Objects.equals(teacherId, ownerId(existing)))
                throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
            return ApiResponse.<LibraryAsset>builder().result(toAsset(existing)).message("Copy saved successfully").build();
        }

        Object saved = null;
        try {
            saved = switch (request.type()) {
                case QUIZ -> saveQuizCopy(request, teacherId);
                case ASSIGNMENT -> saveAssignmentCopy(request, teacherId);
                case FLASHCARD -> saveFlashcardCopy(request, teacherId);
            };
            String assetId = idOf(saved);
            duplicateRequests.complete(reservation, assetId);
            return ApiResponse.<LibraryAsset>builder().result(toAsset(saved)).message("Copy saved successfully").build();
        } catch (RuntimeException failure) {
            if (saved != null) deleteCopy(saved);
            duplicateRequests.abandon(reservation);
            throw failure;
        }
    }

    private Quiz saveQuizCopy(SaveContentCopyRequest request, String teacherId) {
        Quiz source = quizRepository.findByIdAndNotDeleted(request.sourceAssetId())
                .orElseThrow(() -> new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));
        if (!Objects.equals(source.getTeacherId(), teacherId)) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        Quiz quiz = Quiz.builder().title(request.title().trim()).description(trimToNull(request.description()))
                .teacherId(teacherId).visible(false).libraryListed(true)
                .durationMinutes(request.durationMinutes()).maxAttempts(null).questions(new java.util.ArrayList<>()).build();
        Quiz saved = quizRepository.save(quiz);
        var questions = new java.util.ArrayList<Question>();
        for (int index = 0; index < request.questions().size(); index++) {
            SaveContentCopyRequest.QuestionCopy input = request.questions().get(index);
            Question question = Question.builder().questionText(input.questionText().trim())
                    .questionType(input.questionType()).points(input.points()).orderIndex(index + 1)
                    .codeSnippet(input.codeSnippet()).imageUrl(input.imageUrl()).explanation(input.explanation())
                    .correctAnswer(input.correctAnswer()).options(new java.util.ArrayList<>()).build();
            question.setId(new ObjectId().toHexString());
            question.setQuiz(saved);
            for (int optionIndex = 0; optionIndex < input.options().size(); optionIndex++) {
                SaveContentCopyRequest.OptionCopy optionInput = input.options().get(optionIndex);
                Option option = Option.builder().optionText(optionInput.optionText().trim())
                        .imageUrl(optionInput.imageUrl()).isCorrect(optionInput.isCorrect()).orderIndex(optionIndex + 1).build();
                option.setId(new ObjectId().toHexString());
                question.addOption(option);
            }
            questions.add(question);
        }
        questionRepository.saveAll(questions);
        saved.setQuestions(questions);
        return quizRepository.save(saved);
    }

    private Assignment saveAssignmentCopy(SaveContentCopyRequest request, String teacherId) {
        Assignment source = assignmentRepository.findByIdAndIsDeletedFalse(request.sourceAssetId())
                .orElseThrow(() -> new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));
        if (!Objects.equals(source.getTeacherId(), teacherId)) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        Assignment copy = Assignment.builder().title(request.title().trim()).description(trimToNull(request.description()))
                .type(request.assignmentType()).teacherId(teacherId).visible(false).libraryListed(true).build();
        return assignmentRepository.save(copy);
    }

    private FlashcardSet saveFlashcardCopy(SaveContentCopyRequest request, String teacherId) {
        FlashcardSet source = flashcardSetRepository.findByIdAndDeletedFalse(request.sourceAssetId())
                .orElseThrow(() -> new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE));
        if (!Objects.equals(source.getTeacherId(), teacherId)) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        var cards = new java.util.ArrayList<FlashcardSet.Card>();
        for (int index = 0; index < request.cards().size(); index++) {
            SaveContentCopyRequest.FlashcardCopy input = request.cards().get(index);
            cards.add(FlashcardSet.Card.builder().id(new ObjectId().toHexString())
                    .frontContent(input.frontContent().trim()).backContent(input.backContent().trim())
                    .hint(trimToNull(input.hint())).orderIndex(index).build());
        }
        FlashcardSet copy = FlashcardSet.builder().title(request.title().trim())
                .description(trimToNull(request.description())).teacherId(teacherId).visible(false)
                .libraryListed(true).cards(cards).build();
        return flashcardSetRepository.save(copy);
    }

    private void validateCopyPayload(SaveContentCopyRequest request) {
        boolean valid = switch (request.type()) {
            case QUIZ -> request.questions() != null && request.cards() == null && request.assignmentType() == null
                    && (request.durationMinutes() == null || request.durationMinutes() > 0)
                    && (request.maxAttempts() == null || request.maxAttempts() > 0)
                    && request.questions().stream().allMatch(this::isValidQuestionCopy);
            case ASSIGNMENT -> request.assignmentType() != null && request.questions() == null && request.cards() == null;
            case FLASHCARD -> request.cards() != null && request.questions() == null && request.assignmentType() == null;
        };
        if (!valid) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    }

    private boolean isValidQuestionCopy(SaveContentCopyRequest.QuestionCopy question) {
        if (question.points() < 1 || !StringUtils.hasText(question.correctAnswer())) return false;
        List<SaveContentCopyRequest.OptionCopy> options = question.options() == null ? List.of() : question.options();
        long correctCount = options.stream().filter(SaveContentCopyRequest.OptionCopy::isCorrect).count();
        return switch (question.questionType()) {
            case MULTIPLE_CHOICE -> options.size() >= 2 && options.size() <= 6 && correctCount == 1
                    && options.stream().filter(SaveContentCopyRequest.OptionCopy::isCorrect).anyMatch(option ->
                    Objects.equals(question.correctAnswer().trim(), option.optionText().trim()));
            case TRUE_FALSE -> options.size() == 2 && correctCount == 1
                    && options.stream().filter(SaveContentCopyRequest.OptionCopy::isCorrect).anyMatch(option ->
                    Objects.equals(question.correctAnswer().trim(), option.optionText().trim()));
            case SHORT_ANSWER -> options.isEmpty();
        };
    }

    private String payloadHash(SaveContentCopyRequest request) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(objectMapper.writeValueAsBytes(request));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException | JsonProcessingException failure) {
            throw new IllegalStateException("Could not fingerprint copy request", failure);
        }
    }

    private String idOf(Object asset) {
        return switch (asset) {
            case Quiz quiz -> quiz.getId();
            case Assignment assignment -> assignment.getId();
            case FlashcardSet flashcard -> flashcard.getId();
            default -> throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        };
    }

    private void deleteCopy(Object asset) {
        switch (asset) {
            case Quiz quiz -> {
                if (quiz.getQuestions() != null) questionRepository.deleteAll(quiz.getQuestions());
                if (quiz.getId() != null) quizRepository.deleteById(quiz.getId());
            }
            case Assignment assignment -> { if (assignment.getId() != null) assignmentRepository.deleteById(assignment.getId()); }
            case FlashcardSet flashcard -> { if (flashcard.getId() != null) flashcardSetRepository.deleteById(flashcard.getId()); }
            default -> { }
        }
    }

    private void assertSourceOwnership(RoadmapActivityAttachment.AssetType type, String sourceId, String teacherId) {
        boolean owned = switch (type) {
            case QUIZ -> quizRepository.findByIdAndNotDeleted(sourceId)
                    .map(asset -> Objects.equals(asset.getTeacherId(), teacherId)).orElse(false);
            case ASSIGNMENT -> assignmentRepository.findByIdAndIsDeletedFalse(sourceId)
                    .map(asset -> Objects.equals(asset.getTeacherId(), teacherId)).orElse(false);
            case FLASHCARD -> flashcardSetRepository.findByIdAndDeletedFalse(sourceId)
                    .map(asset -> Objects.equals(asset.getTeacherId(), teacherId)).orElse(false);
        };
        if (!owned) throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
    }

    private static String trimToNull(String value) { return StringUtils.hasText(value) ? value.trim() : null; }

    @PostMapping("/assets")
    public ApiResponse<LibraryAsset> create(@Valid @RequestBody CreateLibraryAssetRequest request) {
        if (request.type() == RoadmapActivityAttachment.AssetType.QUIZ)
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        if (request.type() == RoadmapActivityAttachment.AssetType.ASSIGNMENT && request.assignmentType() == null)
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        String teacherId = AuthenticationUtil.getUserIdFromToken();
        LibraryAsset result = switch (request.type()) {
            case QUIZ -> {
                var asset = quizzes.createLibraryQuiz(request.title(), request.description(), request.durationMinutes(), request.maxAttempts(), teacherId);
                yield new LibraryAsset(asset.getId(), "QUIZ", asset.getTitle(), asset.getDescription(), true);
            }
            case ASSIGNMENT -> {
                var asset = assignments.createLibraryAssignment(new CreateAssignmentRequest(request.title(),
                        request.description(), request.assignmentType(), false, null, null, null, request.fileUrl()));
                yield new LibraryAsset(asset.getId(), "ASSIGNMENT", asset.getTitle(), asset.getDescription(), true);
            }
            case FLASHCARD -> {
                var asset = request.initialCards() == null || request.initialCards().isEmpty()
                        ? flashcards.createLibrarySet(request.title(), request.description(), teacherId)
                        : flashcards.createLibrarySetWithInitialCards(request.title(), request.description(), request.initialCards(), teacherId);
                yield new LibraryAsset(asset.getId(), "FLASHCARD", asset.getTitle(), asset.getDescription(), true);
            }
        };
        return ApiResponse.<LibraryAsset>builder().result(result).build();
    }

    @PostMapping("/assets/quiz-with-questions")
    @Transactional(transactionManager = "mongoTransactionManager")
    public ApiResponse<LibraryAsset> createQuizWithQuestions(@Valid @RequestBody CreateLibraryQuizWithQuestionsRequest request) {
        String teacherId = AuthenticationUtil.getUserIdFromToken();
        String payloadHash = fingerprint(request);
        var reservation = duplicateRequests.reserve("QUIZ_CREATE", "NEW", teacherId,
                request.title().trim(), request.requestId(), payloadHash);
        if (reservation.isReplay()) {
            Object replay = mongo.findById(reservation.existingAssetId(), Quiz.class);
            if (!(replay instanceof Quiz quiz) || !Objects.equals(teacherId, quiz.getTeacherId()) || Boolean.TRUE.equals(quiz.getDeleted()))
                throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
            return ApiResponse.<LibraryAsset>builder().result(toAsset(quiz)).build();
        }
        var created = quizzes.createLibraryQuiz(request.title(), request.description(), request.durationMinutes(),
                request.maxAttempts(), request.passingScore(), teacherId);
        if (request.questions() != null && !request.questions().isEmpty())
            questions.batchCreateQuestions(created.getId(), new BatchCreateQuestionsRequest(request.questions()), teacherId);
        duplicateRequests.complete(reservation, created.getId());
        Object saved = mongo.findById(created.getId(), Quiz.class);
        return ApiResponse.<LibraryAsset>builder().result(toAsset(saved)).build();
    }

    private String fingerprint(CreateLibraryQuizWithQuestionsRequest request) {
        try {
            byte[] data = objectMapper.writeValueAsBytes(request);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception error) {
            throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
    }

    @GetMapping("/assets")
    public ApiResponse<LibraryPage> list(@RequestParam RoadmapActivityAttachment.AssetType type,
            @RequestParam(defaultValue = "") String query, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        if (page < 0 || size < 1 || size > 100) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        String ownerId = AuthenticationUtil.getUserIdFromToken();
        Class<?> entityType = entityType(type);
        String deletedField = type == RoadmapActivityAttachment.AssetType.ASSIGNMENT ? "is_deleted" : "deleted";
        Query filter = Query.query(Criteria.where("teacher_id").is(ownerId)
                .and("library_listed").ne(false).and(deletedField).ne(true));
        if (StringUtils.hasText(query)) filter.addCriteria(Criteria.where("title")
                .regex(Pattern.quote(query.trim()), "i"));
        long total = mongo.count(filter, entityType);
        Query paged = Query.of(filter).with(Sort.by(Sort.Direction.ASC, "title")).skip((long) page * size).limit(size);
        List<LibraryAsset> assets = mongo.find(paged, entityType).stream().map(this::toAsset).toList();
        return ApiResponse.<LibraryPage>builder().result(new LibraryPage(assets, page, size, total,
                (int) Math.ceil((double) total / size))).build();
    }

    @GetMapping("/assets/{type}/{assetId}")
    public ApiResponse<LibraryPreview> preview(@PathVariable RoadmapActivityAttachment.AssetType type,
            @PathVariable String assetId) {
        String teacherId = AuthenticationUtil.getUserIdFromToken();
        Object asset = mongo.findById(assetId, entityType(type));
        if (asset == null || Boolean.TRUE.equals(deleted(asset)) || !Objects.equals(teacherId, ownerId(asset)))
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        LibraryPreview result = switch (asset) {
            case Quiz quiz -> new LibraryPreview(quiz.getId(), "QUIZ", quiz.getTitle(), quiz.getDescription(), null,
                    null, quiz.getDurationMinutes(), quiz.getMaxAttempts(),
                    questionRepository.findByQuizIdAndDeletedFalse(quiz.getId()).stream().map(question ->
                            new QuestionPreview(question.getId(), question.getQuestionText(),
                                    question.getQuestionType().name(), question.getCodeSnippet(), question.getImageUrl(),
                                    question.getExplanation(), question.getCorrectAnswer(), question.getPoints(),
                                    question.getOptions().stream().filter(option -> !Boolean.TRUE.equals(option.getDeleted()))
                                            .map(option -> new OptionPreview(option.getId(), option.getOptionText(),
                                                    option.getImageUrl(), option.getIsCorrect(), option.getOrderIndex())).toList())).toList(), null, quiz.getLibraryListed());
            case Assignment assignment -> new LibraryPreview(assignment.getId(), "ASSIGNMENT", assignment.getTitle(),
                    assignment.getDescription(), assignment.getType() == null ? null : assignment.getType().name(),
                    assignment.getFileUrl(), null, null, null, null, assignment.getLibraryListed());
            case FlashcardSet flashcard -> new LibraryPreview(flashcard.getId(), "FLASHCARD", flashcard.getTitle(),
                    flashcard.getDescription(), null, null, null, null, null,
                    flashcard.getCards() == null ? List.of() : flashcard.getCards().stream().map(card ->
                            new FlashcardPreview(card.getId(), card.getFrontContent(), card.getBackContent(), card.getHint(), card.getOrderIndex())).toList(), flashcard.getLibraryListed());
            default -> throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        };
        return ApiResponse.<LibraryPreview>builder().result(result).build();
    }

    @PutMapping("/assets/{type}/{assetId}/listed")
    public ApiResponse<LibraryAsset> setListed(@PathVariable RoadmapActivityAttachment.AssetType type,
            @PathVariable String assetId, @Valid @RequestBody ListedRequest request) {
        String ownerId = AuthenticationUtil.getUserIdFromToken();
        Object asset = mongo.findById(assetId, entityType(type));
        if (asset == null || !Objects.equals(ownerId, ownerId(asset)))
            throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
        setListed(asset, request.listed());
        return ApiResponse.<LibraryAsset>builder().result(toAsset(mongo.save(asset))).build();
    }

    private Class<?> entityType(RoadmapActivityAttachment.AssetType type) {
        return switch (type) {
            case QUIZ -> Quiz.class;
            case ASSIGNMENT -> Assignment.class;
            case FLASHCARD -> FlashcardSet.class;
        };
    }

    private String ownerId(Object asset) {
        return switch (asset) {
            case Quiz quiz -> quiz.getTeacherId();
            case Assignment assignment -> assignment.getTeacherId();
            case FlashcardSet flashcard -> flashcard.getTeacherId();
            default -> null;
        };
    }

    private void setListed(Object asset, boolean listed) {
        switch (asset) {
            case Quiz quiz -> quiz.setLibraryListed(listed);
            case Assignment assignment -> assignment.setLibraryListed(listed);
            case FlashcardSet flashcard -> flashcard.setLibraryListed(listed);
            default -> throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        }
    }

    private Boolean deleted(Object asset) {
        return switch (asset) {
            case Quiz quiz -> quiz.getDeleted();
            case Assignment assignment -> assignment.getIsDeleted();
            case FlashcardSet flashcard -> flashcard.getDeleted();
            default -> true;
        };
    }

    private LibraryAsset toAsset(Object asset) {
        return switch (asset) {
            case Quiz quiz -> new LibraryAsset(quiz.getId(), "QUIZ", quiz.getTitle(), quiz.getDescription(), quiz.getLibraryListed());
            case Assignment assignment -> new LibraryAsset(assignment.getId(), "ASSIGNMENT", assignment.getTitle(), assignment.getDescription(), assignment.getLibraryListed());
            case FlashcardSet flashcard -> new LibraryAsset(flashcard.getId(), "FLASHCARD", flashcard.getTitle(), flashcard.getDescription(), flashcard.getLibraryListed());
            default -> throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
        };
    }

    public record ListedRequest(@NotNull Boolean listed) { }
    public record CreateLibraryAssetRequest(@NotNull RoadmapActivityAttachment.AssetType type,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 255) String title,
            @jakarta.validation.constraints.Size(max = 2000) String description,
            EAssignmentType assignmentType,
            @jakarta.validation.constraints.Min(1) Integer durationMinutes,
            @jakarta.validation.constraints.Min(1) Integer maxAttempts,
            @jakarta.validation.constraints.Size(max = 2048) String fileUrl,
            @Valid @jakarta.validation.constraints.Size(max = 500) List<FlashcardDtos.CardRequest> initialCards) { }
    public record CreateLibraryQuizWithQuestionsRequest(@NotBlank @Size(max = 100) String requestId,
            @NotBlank @Size(max = 255) String title, @Size(max = 2000) String description,
            @jakarta.validation.constraints.Min(1) Integer durationMinutes,
            @jakarta.validation.constraints.Min(0) @jakarta.validation.constraints.Max(100) Integer passingScore,
            @jakarta.validation.constraints.Min(1) Integer maxAttempts,
            @Size(max = 50) List<@Valid CreateQuestionRequest> questions) { }
    public record LibraryAsset(String id, String assetType, String title, String description, Boolean listed) { }
    public record LibraryPage(List<LibraryAsset> data, int page, int size, long totalElements, int totalPages) { }
    public record LibraryPreview(String id, String assetType, String title, String description, String assignmentType,
            String fileUrl, Integer durationMinutes, Integer maxAttempts, List<QuestionPreview> questions,
            List<FlashcardPreview> cards, Boolean listed) { }
    public record QuestionPreview(String id, String questionText, String questionType, String codeSnippet,
            String imageUrl, String explanation, String correctAnswer, Integer points, List<OptionPreview> options) { }
    public record OptionPreview(String id, String optionText, String imageUrl, Boolean isCorrect, Integer orderIndex) { }
    public record FlashcardPreview(String id, String frontContent, String backContent, String hint, Integer orderIndex) { }
}
