package com.techmap.learning.service.impl;

import com.techmap.learning.dto.request.BatchCreateQuestionsRequest;
import com.techmap.learning.dto.request.CreateOptionRequest;
import com.techmap.learning.dto.request.CreateQuestionRequest;
import com.techmap.learning.dto.request.ReorderQuestionsRequest;
import com.techmap.learning.dto.request.SaveQuizContentRequest;
import com.techmap.learning.dto.request.UpdateQuestionRequest;
import com.techmap.learning.dto.response.OptionResponse;
import com.techmap.learning.dto.response.QuestionResponse;
import com.techmap.learning.dto.response.QuizContentResponse;
import com.techmap.learning.entity.Option;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.enums.QuestionType;
import com.techmap.learning.exception.AppException;
import com.techmap.learning.exception.ErrorCode;
import com.techmap.learning.repository.QuestionRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.service.QuestionService;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.bson.types.ObjectId;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class QuestionServiceImpl implements QuestionService {

  QuizRepository quizRepository;
  QuestionRepository questionRepository;
  RoadmapAssetMutationGuard assetMutationGuard;
  com.techmap.learning.mapper.QuizMapper quizMapper;

  @Override
  @Transactional
  public QuestionResponse createQuestion(String quizId, CreateQuestionRequest request, String teacherId) {
    log.info("Creating question for quiz: {} by teacher: {}", quizId, teacherId);

    Quiz quiz = findQuizAndValidate(quizId, teacherId);
    requireMutable(quizId);

    // Validate question type-specific rules
    validateQuestionTypeRules(request.getQuestionType(), request.getOptions(), request.getCorrectAnswer());

    // Auto-assign orderIndex
    Integer maxOrderIndex = questionRepository.findMaxOrderIndexByQuizId(quizId);
    int newOrderIndex = (maxOrderIndex == null) ? 1 : maxOrderIndex + 1;

    // Create question entity
    Question question = Question.builder()
        .questionText(request.getQuestionText())
        .questionType(request.getQuestionType())
        .points(request.getPoints() != null ? request.getPoints() : 1)
        .orderIndex(newOrderIndex)
        .codeSnippet(request.getCodeSnippet())
        .imageUrl(request.getImageUrl())
        .explanation(request.getExplanation())
        .correctAnswer(request.getCorrectAnswer())
        .options(new ArrayList<>())
        .build();
    question.setQuiz(quiz);

    // Add options if provided
    if (request.getOptions() != null && !request.getOptions().isEmpty()) {
      for (int i = 0; i < request.getOptions().size(); i++) {
        CreateOptionRequest optReq = request.getOptions().get(i);
        Option option = Option.builder()
            .optionText(optReq.getOptionText())
            .imageUrl(optReq.getImageUrl())
            .isCorrect(optReq.getIsCorrect())
            .orderIndex(optReq.getOrderIndex() != null ? optReq.getOrderIndex() : i + 1)
            .build();
        option.setId(new ObjectId().toHexString());
        question.addOption(option);
      }
    }

    Question savedQuestion = questionRepository.save(question);
    syncQuizQuestions(quizId);
    log.info("Question created with ID: {}", savedQuestion.getId());

    return toQuestionResponse(savedQuestion);
  }

  @Override
  @Transactional(readOnly = true)
  public QuestionResponse getQuestionById(String quizId, String questionId, String teacherId) {
    log.info("Getting question: {} from quiz: {} for teacher: {}", questionId, quizId, teacherId);

    findQuizAndValidateOwnership(quizId, teacherId);

    Question question = questionRepository.findByIdAndQuizIdAndDeletedFalse(questionId, quizId)
        .orElseThrow(() -> new AppException(ErrorCode.QUESTION_NOT_FOUND));

    return toQuestionResponse(question);
  }

  @Override
  @Transactional(readOnly = true)
  public List<QuestionResponse> getQuestionsByQuizId(String quizId, String teacherId) {
    log.info("Getting all questions for quiz: {} by teacher: {}", quizId, teacherId);

    findQuizAndValidateOwnership(quizId, teacherId);

    List<Question> questions = questionRepository.findByQuizIdAndDeletedFalse(quizId);

    log.info("Found {} questions for quiz: {}", questions.size(), quizId);

    return questions.stream()
        .map(this::toQuestionResponse)
        .toList();
  }

  @Override
  @Transactional
  public QuestionResponse updateQuestion(String quizId, String questionId, UpdateQuestionRequest request,
      String teacherId) {
    log.info("Updating question: {} in quiz: {} by teacher: {}", questionId, quizId, teacherId);

    Quiz quiz = findQuizAndValidate(quizId, teacherId);
    requireMutable(quizId);

    Question question = questionRepository.findByIdAndQuizIdAndDeletedFalse(questionId, quizId)
        .orElseThrow(() -> new AppException(ErrorCode.QUESTION_NOT_FOUND));

    // Determine effective question type (use new if provided, otherwise keep
    // existing)
    QuestionType effectiveType = request.getQuestionType() != null ? request.getQuestionType()
        : question.getQuestionType();

    // If changing question type, validate the new type rules
    if (request.getQuestionType() != null || request.getOptions() != null || request.getCorrectAnswer() != null) {
      List<CreateOptionRequest> effectiveOptions = request.getOptions() != null ? request.getOptions()
          : (needsOptions(effectiveType) ? toCreateOptionRequests(question.getOptions()) : null);
      String effectiveCorrectAnswer = request.getCorrectAnswer() != null ? request.getCorrectAnswer()
          : question.getCorrectAnswer();
      validateQuestionTypeRules(effectiveType, effectiveOptions, effectiveCorrectAnswer);
    }

    // Apply updates
    if (request.getQuestionText() != null) {
      question.setQuestionText(request.getQuestionText());
    }
    if (request.getQuestionType() != null) {
      question.setQuestionType(request.getQuestionType());
    }
    if (request.getPoints() != null) {
      question.setPoints(request.getPoints());
    }
    if (request.getCodeSnippet() != null) {
      question.setCodeSnippet(request.getCodeSnippet());
    }
    if (request.getImageUrl() != null) {
      question.setImageUrl(request.getImageUrl());
    }
    if (request.getExplanation() != null) {
      question.setExplanation(request.getExplanation());
    }
    if (request.getCorrectAnswer() != null) {
      question.setCorrectAnswer(request.getCorrectAnswer());
    }

    // Handle options update
    if (request.getOptions() != null) {
      // Clear existing options
      question.getOptions().clear();

      // Add new options
      for (int i = 0; i < request.getOptions().size(); i++) {
        CreateOptionRequest optReq = request.getOptions().get(i);
        Option option = Option.builder()
            .optionText(optReq.getOptionText())
            .imageUrl(optReq.getImageUrl())
            .isCorrect(optReq.getIsCorrect())
            .orderIndex(optReq.getOrderIndex() != null ? optReq.getOrderIndex() : i + 1)
            .build();
        option.setId(new ObjectId().toHexString());
        question.addOption(option);
      }
    } else if (request.getQuestionType() == QuestionType.SHORT_ANSWER && !question.getOptions().isEmpty()) {
      // Clear options when changing to SHORT_ANSWER
      question.getOptions().clear();
    }

    Question updatedQuestion = questionRepository.save(question);
    syncQuizQuestions(quizId);
    log.info("Question updated: {}", questionId);

    return toQuestionResponse(updatedQuestion);
  }

  @Override
  @Transactional
  public void deleteQuestion(String quizId, String questionId, String teacherId) {
    log.info("Deleting question: {} from quiz: {} by teacher: {}", questionId, quizId, teacherId);

    findQuizAndValidate(quizId, teacherId);
    requireMutable(quizId);

    Question question = questionRepository.findByIdAndQuizIdAndDeletedFalse(questionId, quizId)
        .orElseThrow(() -> new AppException(ErrorCode.QUESTION_NOT_FOUND));

    // Soft delete the question
    question.setDeleted(true);
    question.setDeletedAt(LocalDateTime.now());
    question.setDeletedBy(teacherId);

    questionRepository.save(question);
    syncQuizQuestions(quizId);
    log.info("Question soft deleted: {}", questionId);
  }

  @Override
  @Transactional
  public List<QuestionResponse> reorderQuestions(String quizId, ReorderQuestionsRequest request, String teacherId) {
    log.info("Reordering questions in quiz: {} by teacher: {}", quizId, teacherId);

    findQuizAndValidate(quizId, teacherId);
    requireMutable(quizId);

    List<String> questionIds = request.getQuestionIds();
    List<Question> questions = questionRepository.findAllByIdInAndDeletedFalse(questionIds);

    // Validate all questions exist and belong to this quiz
    if (questions.size() != questionIds.size()) {
      throw new AppException(ErrorCode.QUESTION_NOT_FOUND);
    }

    for (Question q : questions) {
      if (!quizId.equals(q.getQuizId())) {
        throw new AppException(ErrorCode.QUESTION_NOT_FOUND);
      }
    }

    // Create a map for quick lookup
    Map<String, Question> questionMap = questions.stream()
        .collect(Collectors.toMap(Question::getId, q -> q));

    // Update orderIndex based on position in list
    List<Question> updatedQuestions = new ArrayList<>();
    for (int i = 0; i < questionIds.size(); i++) {
      Question question = questionMap.get(questionIds.get(i));
      question.setOrderIndex(i + 1);
      updatedQuestions.add(question);
    }

    questionRepository.saveAll(updatedQuestions);
    syncQuizQuestions(quizId);
    log.info("Questions reordered in quiz: {}", quizId);

    // Return in new order
    return updatedQuestions.stream()
        .sorted((a, b) -> a.getOrderIndex().compareTo(b.getOrderIndex()))
        .map(this::toQuestionResponse)
        .toList();
  }

  @Override
  @Transactional
  public List<QuestionResponse> batchCreateQuestions(String quizId, BatchCreateQuestionsRequest request,
      String teacherId) {
    log.info("Batch creating {} questions in quiz: {} by teacher: {}", request.getQuestions().size(), quizId,
        teacherId);

    Quiz quiz = findQuizAndValidate(quizId, teacherId);
    requireMutable(quizId);

    // Validate all questions before creating any
    for (int i = 0; i < request.getQuestions().size(); i++) {
      CreateQuestionRequest qReq = request.getQuestions().get(i);
      try {
        validateQuestionTypeRules(qReq.getQuestionType(), qReq.getOptions(), qReq.getCorrectAnswer());
      } catch (AppException e) {
        log.warn("Validation failed for question at index {}: {}", i, e.getMessage());
        throw e;
      }
    }

    // Get starting orderIndex
    Integer maxOrderIndex = questionRepository.findMaxOrderIndexByQuizId(quizId);
    int currentOrderIndex = (maxOrderIndex == null) ? 1 : maxOrderIndex + 1;

    List<Question> createdQuestions = new ArrayList<>();

    for (CreateQuestionRequest qReq : request.getQuestions()) {
      Question question = Question.builder()
          .questionText(qReq.getQuestionText())
          .questionType(qReq.getQuestionType())
          .points(qReq.getPoints() != null ? qReq.getPoints() : 1)
          .orderIndex(currentOrderIndex++)
          .codeSnippet(qReq.getCodeSnippet())
          .imageUrl(qReq.getImageUrl())
          .explanation(qReq.getExplanation())
          .correctAnswer(qReq.getCorrectAnswer())
          .options(new ArrayList<>())
          .build();
      question.setQuiz(quiz);

      if (qReq.getOptions() != null && !qReq.getOptions().isEmpty()) {
        for (int i = 0; i < qReq.getOptions().size(); i++) {
          CreateOptionRequest optReq = qReq.getOptions().get(i);
          Option option = Option.builder()
              .optionText(optReq.getOptionText())
              .imageUrl(optReq.getImageUrl())
              .isCorrect(optReq.getIsCorrect())
              .orderIndex(optReq.getOrderIndex() != null ? optReq.getOrderIndex() : i + 1)
              .build();
          option.setId(new ObjectId().toHexString());
          question.addOption(option);
        }
      }

      createdQuestions.add(question);
    }

    List<Question> savedQuestions = questionRepository.saveAll(createdQuestions);
    syncQuizQuestions(quizId);
    log.info("Batch created {} questions in quiz: {}", savedQuestions.size(), quizId);

    return savedQuestions.stream()
        .map(this::toQuestionResponse)
        .toList();
  }

  // ==================== Helper Methods ====================

  @Override
  @Transactional(transactionManager = "mongoTransactionManager")
  public QuizContentResponse saveQuizContent(String quizId, SaveQuizContentRequest request, String teacherId) {
    Quiz quiz = findQuizAndValidate(quizId, teacherId);
    requireMutable(quizId);
    if (quiz.getKnowledgeCheckPublicationId() != null) throw new AppException(ErrorCode.QUIZ_NOT_DRAFT);

    List<Question> existing = questionRepository.findByQuizIdAndDeletedFalse(quizId);
    Map<String, Question> existingById = existing.stream().collect(Collectors.toMap(Question::getId, q -> q));
    List<Question> nextQuestions = new ArrayList<>();
    List<SaveQuizContentRequest.QuestionContent> requested = request.getQuestions() == null ? List.of() : request.getQuestions();
    Set<String> requestedQuestionIds = new HashSet<>();
    for (int index = 0; index < requested.size(); index++) {
      var item = requested.get(index);
      if (item.getId() != null && !requestedQuestionIds.add(item.getId()))
        throw new AppException(ErrorCode.INVALID_REQUEST);
      validateQuestionTypeRules(item.getQuestionType(), toCreateOptionContentRequests(item.getOptions()), item.getCorrectAnswer());
      Question question = item.getId() == null ? new Question() : existingById.get(item.getId());
      if (question == null) throw new AppException(ErrorCode.QUESTION_NOT_FOUND);
      question.setQuiz(quiz);
      question.setQuestionText(item.getQuestionText());
      question.setQuestionType(item.getQuestionType());
      question.setPoints(item.getPoints() == null ? 1 : item.getPoints());
      question.setOrderIndex(index + 1);
      question.setCodeSnippet(item.getCodeSnippet());
      question.setImageUrl(item.getImageUrl());
      question.setExplanation(item.getExplanation());
      question.setCorrectAnswer(item.getCorrectAnswer());

      Map<String, Option> priorOptions = question.getOptions() == null ? Map.of() : question.getOptions().stream()
          .filter(option -> !Boolean.TRUE.equals(option.getDeleted()))
          .filter(option -> option.getId() != null)
          .collect(Collectors.toMap(Option::getId, option -> option, (left, right) -> left));
      List<Option> options = new ArrayList<>();
      List<SaveQuizContentRequest.OptionContent> requestedOptions = item.getOptions() == null ? List.of() : item.getOptions();
      Set<String> requestedOptionIds = new HashSet<>();
      for (int optionIndex = 0; optionIndex < requestedOptions.size(); optionIndex++) {
        var optionItem = requestedOptions.get(optionIndex);
        if (optionItem.getId() != null && !requestedOptionIds.add(optionItem.getId()))
          throw new AppException(ErrorCode.INVALID_REQUEST);
        Option option = optionItem.getId() == null ? new Option() : priorOptions.get(optionItem.getId());
        if (option == null) throw new AppException(ErrorCode.INVALID_REQUEST);
        if (option.getId() == null) option.setId(new ObjectId().toHexString());
        option.setOptionText(optionItem.getOptionText());
        option.setImageUrl(optionItem.getImageUrl());
        option.setIsCorrect(optionItem.getIsCorrect());
        option.setOrderIndex(optionIndex);
        option.setQuestion(question);
        options.add(option);
      }
      question.setOptions(options);
      if (question.getId() == null) question.setId(new ObjectId().toHexString());
      nextQuestions.add(question);
    }

    List<Question> removed = existing.stream().filter(question -> nextQuestions.stream()
        .noneMatch(next -> next.getId().equals(question.getId()))).toList();
    removed.forEach(question -> {
      question.setDeleted(true);
      question.setDeletedAt(LocalDateTime.now());
      question.setDeletedBy(teacherId);
    });

    quiz.setTitle(request.getTitle().trim());
    quiz.setDescription(request.getDescription() == null || request.getDescription().isBlank() ? null : request.getDescription().trim());
    quiz.setDurationMinutes(request.getDurationMinutes());
    if (request.getPassingScore() != null) quiz.setPassingScore(request.getPassingScore());
    quiz.setMaxAttempts(request.getMaxAttempts());
    quiz.setStartDate(request.getStartDate());
    quiz.setEndDate(request.getEndDate());
    quiz.setQuestions(nextQuestions);
    Quiz savedQuiz = quizRepository.save(quiz);
    questionRepository.saveAll(nextQuestions);
    if (!removed.isEmpty()) questionRepository.saveAll(removed);
    return QuizContentResponse.builder()
        .quiz(quizMapper.toDetailResponse(savedQuiz))
        .questions(nextQuestions.stream().map(this::toQuestionResponse).toList())
        .build();
  }

  private List<CreateOptionRequest> toCreateOptionContentRequests(List<SaveQuizContentRequest.OptionContent> options) {
    if (options == null) return List.of();
    return options.stream().map(option -> CreateOptionRequest.builder()
        .optionText(option.getOptionText()).imageUrl(option.getImageUrl()).isCorrect(option.getIsCorrect()).orderIndex(option.getOrderIndex()).build()).toList();
  }

  private void requireMutable(String quizId) {
    if (!assetMutationGuard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, quizId))
      throw new AppException(ErrorCode.LEARNING_ASSET_IMMUTABLE);
  }

  /**
   * Find quiz by ID for a write, validating ownership and DRAFT status. Every question write path calls this first
   * and then {@link #requireMutable(String)}, so a non-owner never learns whether a quiz is immutable.
   */
  private Quiz findQuizAndValidate(String quizId, String teacherId) {
    Quiz quiz = quizRepository.findByIdAndNotDeleted(quizId)
        .orElseThrow(() -> new AppException(ErrorCode.QUIZ_NOT_FOUND));

    validateOwnership(quiz, teacherId);
    validateDraftStatus(quiz);

    return quiz;
  }

  /**
   * Find quiz by ID and validate ownership only (for read operations).
   */
  private Quiz findQuizAndValidateOwnership(String quizId, String teacherId) {
    Quiz quiz = quizRepository.findByIdAndNotDeleted(quizId)
        .orElseThrow(() -> new AppException(ErrorCode.QUIZ_NOT_FOUND));

    validateOwnership(quiz, teacherId);

    return quiz;
  }

  /**
   * Validate that the teacher owns the quiz.
   */
  private void validateOwnership(Quiz quiz, String teacherId) {
    if (!quiz.getTeacherId().equals(teacherId)) {
      log.warn("Teacher {} does not own quiz {}", teacherId, quiz.getId());
      throw new AppException(ErrorCode.QUIZ_NOT_OWNED);
    }
  }

  /**
   * Validate that the quiz is in DRAFT status.
   */
  private void validateDraftStatus(Quiz quiz) {
    if (quiz.getKnowledgeCheckPublicationId() != null) throw new AppException(ErrorCode.QUIZ_NOT_DRAFT);
    // If quiz has a status field, check it. Otherwise, consider visible=false as
    // draft.
    // For now, we allow modification on any non-deleted quiz owned by the teacher.
    // This can be enhanced when status field is added to Quiz entity.
  }

  private void syncQuizQuestions(String quizId) {
    quizRepository.findByIdAndNotDeleted(quizId).ifPresent(quiz -> {
      List<Question> currentQuestions = questionRepository.findByQuizIdAndDeletedFalse(quizId);
      currentQuestions.forEach(question -> question.setQuiz(quiz));
      quiz.setQuestions(new ArrayList<>(currentQuestions));
      quizRepository.save(quiz);
    });
  }

  /**
   * Validate question type-specific rules.
   */
  private void validateQuestionTypeRules(QuestionType type, List<CreateOptionRequest> options, String correctAnswer) {
    switch (type) {
      case MULTIPLE_CHOICE -> validateMultipleChoiceOptions(options);
      case TRUE_FALSE -> validateTrueFalseOptions(options);
      case SHORT_ANSWER -> validateShortAnswer(correctAnswer);
    }
  }

  /**
   * Validate MULTIPLE_CHOICE: 2-6 options, exactly one correct.
   */
  private void validateMultipleChoiceOptions(List<CreateOptionRequest> options) {
    if (options == null || options.size() < 2 || options.size() > 6) {
      throw new AppException(ErrorCode.INVALID_OPTIONS_COUNT);
    }

    long correctCount = options.stream().filter(o -> Boolean.TRUE.equals(o.getIsCorrect())).count();
    if (correctCount != 1) {
      throw new AppException(ErrorCode.NO_CORRECT_OPTION);
    }
  }

  /**
   * Validate TRUE_FALSE: exactly 2 options, one correct.
   */
  private void validateTrueFalseOptions(List<CreateOptionRequest> options) {
    if (options == null || options.size() != 2) {
      throw new AppException(ErrorCode.INVALID_OPTIONS_COUNT);
    }

    long correctCount = options.stream().filter(o -> Boolean.TRUE.equals(o.getIsCorrect())).count();
    if (correctCount != 1) {
      throw new AppException(ErrorCode.NO_CORRECT_OPTION);
    }
  }

  /**
   * Validate SHORT_ANSWER: correctAnswer is required.
   */
  private void validateShortAnswer(String correctAnswer) {
    if (correctAnswer == null || correctAnswer.isBlank()) {
      throw new AppException(ErrorCode.CORRECT_ANSWER_REQUIRED);
    }
  }

  /**
   * Check if question type needs options.
   */
  private boolean needsOptions(QuestionType type) {
    return type == QuestionType.MULTIPLE_CHOICE || type == QuestionType.TRUE_FALSE;
  }

  /**
   * Convert existing options to CreateOptionRequest for validation.
   */
  private List<CreateOptionRequest> toCreateOptionRequests(List<Option> options) {
    if (options == null)
      return null;
    return options.stream()
        .filter(o -> !Boolean.TRUE.equals(o.getDeleted()))
        .map(o -> CreateOptionRequest.builder()
            .optionText(o.getOptionText())
            .imageUrl(o.getImageUrl())
            .isCorrect(o.getIsCorrect())
            .orderIndex(o.getOrderIndex())
            .build())
        .toList();
  }

  /**
   * Convert Question entity to QuestionResponse DTO.
   */
  private QuestionResponse toQuestionResponse(Question question) {
    List<OptionResponse> optionResponses = question.getOptions().stream()
        .filter(o -> !Boolean.TRUE.equals(o.getDeleted()))
        .map(o -> OptionResponse.builder()
            .id(o.getId())
            .optionText(o.getOptionText())
            .imageUrl(o.getImageUrl())
            .isCorrect(o.getIsCorrect())
            .orderIndex(o.getOrderIndex())
            .build())
        .toList();

    return QuestionResponse.builder()
        .id(question.getId())
        .questionText(question.getQuestionText())
        .questionType(question.getQuestionType())
        .points(question.getPoints())
        .orderIndex(question.getOrderIndex())
        .codeSnippet(question.getCodeSnippet())
        .imageUrl(question.getImageUrl())
        .explanation(question.getExplanation())
        .correctAnswer(question.getCorrectAnswer())
        .options(optionResponses.isEmpty() ? null : optionResponses)
        .build();
  }
}
