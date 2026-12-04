package com.techmap.learning.service.impl;

import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.ClassActivityPlacementService;
import com.memap.grpc.profile.UserProfileData;
import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.request.DuplicateContentRequest;
import com.techmap.learning.dto.request.QuizFilterParams;
import com.techmap.learning.dto.request.UpdateQuizRequest;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.dto.response.QuizListResponse;
import com.techmap.learning.dto.response.QuizUserStatusResponse;
import com.techmap.learning.dto.response.enums.EStatusTakeQuiz;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Option;
import com.techmap.learning.exception.AppException;
import com.techmap.learning.exception.ErrorCode;
import com.techmap.learning.mapper.QuizMapper;
import com.techmap.learning.repository.QuestionRepository;
import com.techmap.learning.repository.QuizAttemptRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.service.QuizService;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import com.techmap.learning.service.AssetDuplicateRequestService;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.grpc.client.IProfileGrpcClient;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.enums.ERole;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class QuizServiceImpl implements QuizService {

  QuizRepository quizRepository;
  QuizAttemptRepository quizAttemptRepository;
  QuizMapper quizMapper;
  RoadMapRepository roadMapRepository;
  IProfileGrpcClient profileGrpcClient;
  ClassRoadmapAllocationService classRoadmapAllocationService;
  ClassActivityPlacementService classActivityPlacementService;
  RoadmapVersionService roadmapVersionService;
  RoadmapAssetMutationGuard assetMutationGuard;
  QuestionRepository questionRepository;
  AssetDuplicateRequestService duplicateRequests;

  @Override
  @Transactional
  public QuizDetailResponse createQuiz(CreateQuizRequest request, String teacherId) {
    log.info("Creating quiz for teacher: {}", teacherId);

    RoadMap roadMap = validateTeacherRoadmapAccess(request.getRoadmapId(), teacherId);
    validateNodeScope(request.getNodeId(), roadMap);

    Quiz quiz = quizMapper.toEntity(request);
    quiz.setTeacherId(teacherId);
    quiz.setLibraryListed(false);
    quiz.setMaxAttempts(null);

    Quiz savedQuiz = quizRepository.save(quiz);
    log.info("Quiz created with ID: {}", savedQuiz.getId());

    QuizDetailResponse response = quizMapper.toDetailResponse(savedQuiz);
    enrichWithRoadmapName(response, savedQuiz.getRoadmapId());
    return response;
  }

  @Override
  @Transactional
  public QuizDetailResponse createLibraryQuiz(String title, String description, Integer durationMinutes, Integer maxAttempts, String teacherId) {
    return createLibraryQuiz(title, description, durationMinutes, maxAttempts, 80, teacherId);
  }

  @Override
  @Transactional
  public QuizDetailResponse createLibraryQuiz(String title, String description, Integer durationMinutes, Integer maxAttempts,
      Integer passingScore, String teacherId) {
    if (!StringUtils.hasText(title) || title.trim().length() > 255
        || (description != null && description.length() > 2000)) {
      throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    }
    Quiz quiz = Quiz.builder().title(title.trim()).description(StringUtils.hasText(description) ? description.trim() : null)
        .teacherId(teacherId).roadmapId(null).nodeId(null).visible(false).libraryListed(true)
        .durationMinutes(durationMinutes == null ? 20 : durationMinutes)
        .passingScore(passingScore == null ? 80 : passingScore).maxAttempts(null).questions(new ArrayList<>()).build();
    return quizMapper.toDetailResponse(quizRepository.save(quiz));
  }

  @Override
  @Transactional
  public QuizDetailResponse createDraftQuiz(CreateQuizRequest request, String teacherId) {
    if (request == null || !StringUtils.hasText(request.getTitle()) || request.getTitle().trim().length() > 255
        || (request.getDescription() != null && request.getDescription().length() > 2000)) {
      throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    }
    Quiz quiz = Quiz.builder().title(request.getTitle().trim())
        .description(StringUtils.hasText(request.getDescription()) ? request.getDescription().trim() : null)
        .teacherId(teacherId).roadmapId(null).nodeId(null).visible(false).libraryListed(false)
        .durationMinutes(request.getDurationMinutes() == null ? 20 : request.getDurationMinutes())
        .passingScore(request.getPassingScore() == null ? 80 : request.getPassingScore())
        .maxAttempts(null)
        .startDate(request.getStartDate()).endDate(request.getEndDate()).questions(new ArrayList<>()).build();
    return quizMapper.toDetailResponse(quizRepository.save(quiz));
  }

  @Override
  @Transactional
  public QuizDetailResponse duplicateQuiz(String quizId, DuplicateContentRequest request, String teacherId) {
    Quiz source = findQuizByIdAndNotDeleted(quizId);
    validateOwnership(source, teacherId);
    if (request == null || !StringUtils.hasText(request.title()) || !StringUtils.hasText(request.requestId())) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    var reservation = duplicateRequests.reserve("QUIZ", quizId, teacherId, request.title().trim(), request.requestId());
    if (reservation.isReplay()) return quizMapper.toDetailResponse(findQuizByIdAndNotDeleted(reservation.existingAssetId()));
    Quiz copy = Quiz.builder().title(request.title().trim()).description(source.getDescription())
        .teacherId(teacherId).roadmapId(null).nodeId(null).visible(false).libraryListed(false)
        .durationMinutes(source.getDurationMinutes()).passingScore(source.getPassingScore() == null ? 80 : source.getPassingScore())
        .maxAttempts(null)
        .questions(new ArrayList<>()).build();
    // The question endpoints read the Question collection, so the copy needs real Question records (not only the
    // embedded list). Save the empty copy first to get its id, then create the questions the same way createQuestion
    // stores them and finally sync the embedded list. The source is only read.
    Quiz savedCopy = quizRepository.save(copy);
    List<Question> copies = new ArrayList<>();
    for (Question question : questionsToCopy(source)) {
      Map<String, String> newOptionIds = new HashMap<>();
      Question questionCopy = Question.builder().questionText(question.getQuestionText())
          .questionType(question.getQuestionType()).points(question.getPoints()).orderIndex(question.getOrderIndex())
          .codeSnippet(question.getCodeSnippet()).imageUrl(question.getImageUrl())
          .explanation(question.getExplanation()).options(new ArrayList<>()).build();
      if (question.getOptions() != null) {
        for (Option option : question.getOptions()) {
          if (Boolean.TRUE.equals(option.getDeleted())) continue;
          Option optionCopy = Option.builder().optionText(option.getOptionText()).imageUrl(option.getImageUrl())
              .isCorrect(option.getIsCorrect()).orderIndex(option.getOrderIndex()).build();
          optionCopy.setId(new ObjectId().toHexString());
          if (option.getId() != null) newOptionIds.put(option.getId(), optionCopy.getId());
          questionCopy.addOption(optionCopy);
        }
      }
      // Published AI quizzes store the correct answer as an option id; point it at the copy's option.
      String correctAnswer = question.getCorrectAnswer();
      questionCopy.setCorrectAnswer(correctAnswer != null ? newOptionIds.getOrDefault(correctAnswer, correctAnswer) : null);
      questionCopy.setQuiz(savedCopy);
      copies.add(questionRepository.save(questionCopy));
    }
    Quiz saved = null;
    try {
      copies.forEach(question -> question.setQuiz(savedCopy));
      savedCopy.setQuestions(new ArrayList<>(copies));
      saved = quizRepository.save(savedCopy);
      duplicateRequests.complete(reservation, saved.getId());
      return quizMapper.toDetailResponse(saved);
    } catch (RuntimeException failure) {
      // Remove the partially created copy and release the reservation so the same requestId can be retried.
      copies.forEach(question -> { if (question.getId() != null) questionRepository.deleteById(question.getId()); });
      if (savedCopy.getId() != null) quizRepository.deleteById(savedCopy.getId());
      duplicateRequests.abandon(reservation);
      throw failure;
    }
  }

  /** Not-deleted questions of the source: the Question collection is authoritative, the embedded list is the fallback for older quizzes. */
  private List<Question> questionsToCopy(Quiz source) {
    List<Question> stored = questionRepository.findByQuizIdAndDeletedFalse(source.getId());
    if (stored != null && !stored.isEmpty()) return stored;
    if (source.getQuestions() == null) return List.of();
    return source.getQuestions().stream().filter(question -> !Boolean.TRUE.equals(question.getDeleted())).toList();
  }

  @Override
  @Transactional
  public QuizDetailResponse toggleVisibility(String quizId, boolean visible, String teacherId) {
    log.info("Toggling visibility for quiz: {} to {}", quizId, visible);

    Quiz quiz = findQuizById(quizId);
    validateOwnership(quiz, teacherId);
    if (!assetMutationGuard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, quizId))
      throw new AppException(com.techmap.learning.exception.ErrorCode.LEARNING_ASSET_IMMUTABLE);

    quiz.setVisible(visible);
    Quiz updatedQuiz = quizRepository.save(quiz);
    log.info("Quiz visibility updated: {} -> {}", quizId, visible);

    QuizDetailResponse response = quizMapper.toDetailResponse(updatedQuiz);
    enrichWithRoadmapName(response, updatedQuiz.getRoadmapId());
    return response;
  }

  @Override
  @Transactional
  public void deleteQuiz(String quizId, String teacherId) {
    log.info("Soft deleting quiz: {}", quizId);

    Quiz quiz = findQuizById(quizId);
    validateOwnership(quiz, teacherId);
    if (quiz.getKnowledgeCheckPublicationId() != null) throw new AppException(ErrorCode.QUIZ_NOT_DRAFT);
    if (!assetMutationGuard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, quizId))
      throw new AppException(com.techmap.learning.exception.ErrorCode.LEARNING_ASSET_IMMUTABLE);

    quiz.setDeleted(true);
    quiz.setDeletedAt(LocalDateTime.now());
    quiz.setDeletedBy(teacherId);

    quizRepository.save(quiz);
    log.info("Quiz soft deleted: {}", quizId);
  }

  @Override
  @Transactional(readOnly = true)
  public QuizDetailResponse getQuizById(String quizId, String teacherId) {
    log.info("Getting quiz by ID: {} for teacher: {}", quizId, teacherId);

    Quiz quiz = findQuizByIdAndNotDeleted(quizId);

    QuizDetailResponse response = quizMapper.toDetailResponse(quiz);
    enrichWithRoadmapName(response, resolveRoadmapId(quiz, Map.of()));
    return response;
  }

  @Override
  @Transactional(readOnly = true)
  public QuizListResponse getMyQuizzes(String teacherId, QuizFilterParams params, Pageable pageable) {
    log.info("Getting quizzes for teacher: {} with filters: {}", teacherId, params);

    String searchTerm = normalizeFilter(params != null ? params.getSearch() : null);
    String roadmapId = normalizeFilter(params != null ? params.getRoadmapId() : null);
    String nodeId = normalizeFilter(params != null ? params.getNodeId() : null);
    Boolean visible = params != null ? params.getVisible() : null;

    Page<Quiz> quizPage = findTeacherQuizzes(teacherId, roadmapId, nodeId, searchTerm, visible, pageable);

    List<QuizDetailResponse> quizDetails = quizPage.getContent().stream()
        .map(quizMapper::toDetailResponse)
        .toList();

    enrichWithRoadmapNames(quizDetails, quizPage.getContent());
    enrichWithTeacherNames(quizDetails);

    return QuizListResponse.builder()
        .data(quizDetails)
        .currentPage(quizPage.getNumber())
        .totalPages(quizPage.getTotalPages())
        .totalElements(quizPage.getTotalElements())
        .pageSize(quizPage.getSize())
        .hasNext(quizPage.hasNext())
        .hasPrevious(quizPage.hasPrevious())
        .build();
  }

  private Page<Quiz> findTeacherQuizzes(
      String teacherId,
      String roadmapId,
      String nodeId,
      String searchTerm,
      Boolean visible,
      Pageable pageable) {

    if (StringUtils.hasText(nodeId)) {
      if (visible != null) {
        return quizRepository.findByTeacherIdAndDeletedFalseAndNodeIdAndVisible(teacherId, nodeId, visible, pageable);
      }
      return quizRepository.findByTeacherIdAndDeletedFalseAndNodeId(teacherId, nodeId, pageable);
    }

    if (StringUtils.hasText(roadmapId)) {
      RoadMap roadMap = validateTeacherRoadmapAccess(roadmapId, teacherId);
      List<Quiz> filteredQuizzes = getRoadmapScopedQuizzes(List.of(roadMap), false).stream()
          .filter(quiz -> !StringUtils.hasText(searchTerm)
              || Optional.ofNullable(quiz.getTitle()).orElse("").toLowerCase().contains(searchTerm.toLowerCase()))
          .filter(quiz -> visible == null || Objects.equals(quiz.getVisible(), visible))
          .toList();
      return toPage(filteredQuizzes, pageable);
    }

    if (StringUtils.hasText(searchTerm) && visible != null) {
      return quizRepository.findByTeacherIdAndDeletedFalseAndVisibleAndTitleContainingIgnoreCase(
          teacherId, visible, searchTerm, pageable);
    }
    if (StringUtils.hasText(searchTerm)) {
      return quizRepository.findByTeacherIdAndDeletedFalseAndTitleContainingIgnoreCase(
          teacherId, searchTerm, pageable);
    }
    if (visible != null) {
      return quizRepository.findByTeacherIdAndDeletedFalseAndVisible(teacherId, visible, pageable);
    }
    return quizRepository.findByTeacherIdAndDeletedFalse(teacherId, pageable);
  }

  private String normalizeFilter(String value) {
    if (!StringUtils.hasText(value)) {
      return null;
    }
    return value.trim();
  }

  @Override
  @Transactional
  public QuizDetailResponse updateQuiz(String quizId, UpdateQuizRequest request, String teacherId) {
    log.info("Updating quiz: {} by teacher: {}", quizId, teacherId);

    Quiz quiz = findQuizByIdAndNotDeleted(quizId);
    validateOwnership(quiz, teacherId);
    if (quiz.getKnowledgeCheckPublicationId() != null) throw new AppException(ErrorCode.QUIZ_NOT_DRAFT);
    if (!assetMutationGuard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, quizId))
      throw new AppException(com.techmap.learning.exception.ErrorCode.LEARNING_ASSET_IMMUTABLE);

    String nextRoadmapId = request.getRoadmapId() != null ? request.getRoadmapId() : quiz.getRoadmapId();
    String nextNodeId = request.getNodeId() != null ? request.getNodeId() : quiz.getNodeId();
    RoadMap roadMap = validateTeacherRoadmapAccess(nextRoadmapId, teacherId);
    validateNodeScope(nextNodeId, roadMap);

    quizMapper.updateEntityFromRequest(quiz, request);

    Quiz updatedQuiz = quizRepository.save(quiz);
    log.info("Quiz updated: {}", quizId);

    QuizDetailResponse response = quizMapper.toDetailResponse(updatedQuiz);
    enrichWithRoadmapName(response, updatedQuiz.getRoadmapId());
    return response;
  }

  @Override
  @Transactional(readOnly = true)
  public QuizListResponse getAvailableQuizzes(String studentId, String roadmapId, String nodeId, String allocationId, Pageable pageable) {
    log.info("Getting available quizzes for student: {}", studentId);

    List<RoadMap> scopedRoadmaps;
    if (StringUtils.hasText(allocationId)) {
      if (!StringUtils.hasText(roadmapId)) {
        throw new AppException(ErrorCode.INVALID_REQUEST);
      }
      var allocation = classRoadmapAllocationService.requireLearnerAllocationForRoadmap(
          allocationId, roadmapId, studentId);
      var published = roadmapVersionService.getCurrent(roadmapId);
      RoadMap roadmap = roadmapFromPublishedVersion(roadmapId, published.name(), published.nodes());
      if (StringUtils.hasText(nodeId)) {
        validateNodeScope(nodeId, roadmap);
      }
      scopedRoadmaps = List.of(roadmap);
    } else {
      List<RoadMap> accessibleRoadmaps = getAccessibleStudentRoadmaps(studentId);
      scopedRoadmaps = resolveStudentScopedRoadmaps(accessibleRoadmaps, roadmapId, nodeId);
    }

    if (scopedRoadmaps.isEmpty()) {
      log.debug("No roadmap IDs found for student: {}", studentId);
      return QuizListResponse.builder()
          .data(List.of())
          .currentPage(pageable.getPageNumber())
          .totalPages(0)
          .totalElements(0)
          .pageSize(pageable.getPageSize())
          .hasNext(false)
          .hasPrevious(false)
          .build();
    }

    List<Quiz> availableQuizzes = StringUtils.hasText(allocationId)
        ? getPublishedQuizAssets(roadmapId, allocationId, studentId, nodeId)
        : getRoadmapScopedQuizzes(scopedRoadmaps, true).stream()
            .filter(quiz -> !StringUtils.hasText(nodeId) || Objects.equals(quiz.getNodeId(), nodeId))
            .toList();
    Page<Quiz> quizPage = toPage(availableQuizzes, pageable);

    List<QuizDetailResponse> quizDetails = quizPage.getContent().stream()
        .map(quizMapper::toDetailResponse)
        .toList();

    enrichWithRoadmapNames(quizDetails, quizPage.getContent());
    enrichWithStatusTakeQuiz(quizDetails, studentId);

    return QuizListResponse.builder()
        .data(quizDetails)
        .currentPage(quizPage.getNumber())
        .totalPages(quizPage.getTotalPages())
        .totalElements(quizPage.getTotalElements())
        .pageSize(pageable.getPageSize())
        .hasNext(quizPage.hasNext())
        .hasPrevious(quizPage.hasPrevious())
        .build();
  }

  private Page<Quiz> toPage(List<Quiz> quizzes, Pageable pageable) {
    List<Quiz> sortedQuizzes = sortQuizzes(quizzes, pageable.getSort());
    int start = (int) pageable.getOffset();
    if (start >= sortedQuizzes.size()) {
      return new PageImpl<>(List.of(), pageable, sortedQuizzes.size());
    }
    int end = Math.min(start + pageable.getPageSize(), sortedQuizzes.size());
    return new PageImpl<>(sortedQuizzes.subList(start, end), pageable, sortedQuizzes.size());
  }

  private List<Quiz> sortQuizzes(List<Quiz> quizzes, Sort sort) {
    if (quizzes == null || quizzes.isEmpty()) {
      return List.of();
    }

    Comparator<Quiz> comparator = null;
    for (Sort.Order order : sort) {
      Comparator<Quiz> nextComparator = getQuizComparator(order.getProperty());
      if (nextComparator == null) {
        continue;
      }
      if (order.isDescending()) {
        nextComparator = nextComparator.reversed();
      }
      comparator = comparator == null ? nextComparator : comparator.thenComparing(nextComparator);
    }

    Comparator<Quiz> finalComparator = comparator != null
        ? comparator
        : Comparator.comparing(Quiz::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()));

    return quizzes.stream().sorted(finalComparator).toList();
  }

  private Comparator<Quiz> getQuizComparator(String property) {
    return switch (property) {
      case "title" -> Comparator.comparing(quiz -> Optional.ofNullable(quiz.getTitle()).orElse(""),
          String.CASE_INSENSITIVE_ORDER);
      case "startDate" -> Comparator.comparing(Quiz::getStartDate, Comparator.nullsLast(Comparator.naturalOrder()));
      case "endDate" -> Comparator.comparing(Quiz::getEndDate, Comparator.nullsLast(Comparator.naturalOrder()));
      case "createdAt" -> Comparator.comparing(Quiz::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()));
      case "updatedAt" -> Comparator.comparing(Quiz::getUpdatedAt, Comparator.nullsLast(Comparator.naturalOrder()));
      default -> null;
    };
  }

  private Quiz findQuizById(String quizId) {
    return quizRepository.findById(quizId)
        .orElseThrow(() -> new AppException(ErrorCode.QUIZ_NOT_FOUND));
  }

  private Quiz findQuizByIdAndNotDeleted(String quizId) {
    return quizRepository.findByIdAndNotDeleted(quizId)
        .orElseThrow(() -> new AppException(ErrorCode.QUIZ_NOT_FOUND));
  }

  private void validateOwnership(Quiz quiz, String teacherId) {
    if (!quiz.getTeacherId().equals(teacherId)) {
      log.warn("Teacher {} does not own quiz {}", teacherId, quiz.getId());
      throw new AppException(ErrorCode.QUIZ_NOT_OWNED);
    }
  }

  private void enrichWithStatusTakeQuiz(List<QuizDetailResponse> responses, String studentId) {
    if (responses == null || responses.isEmpty()) {
      return;
    }

    List<String> quizIds = responses.stream()
        .map(QuizDetailResponse::getId)
        .filter(Objects::nonNull)
        .toList();

    if (quizIds.isEmpty()) {
      responses.forEach(r -> r.setStatusTakeQuiz(EStatusTakeQuiz.START));
      return;
    }

    Set<String> inProgressSet = Set.copyOf(
        quizAttemptRepository.findQuizIdsWithInProgressAttempt(quizIds, studentId));

    Map<String, Long> submittedCountMap = quizAttemptRepository
        .findSubmittedAttemptsForQuizIds(quizIds, studentId).stream()
        .map(QuizAttempt::getQuizId)
        .filter(Objects::nonNull)
        .collect(Collectors.groupingBy(id -> id, Collectors.counting()));

    responses.forEach(r -> {
      if (inProgressSet.contains(r.getId())) {
        r.setStatusTakeQuiz(EStatusTakeQuiz.CONTINUE);
        return;
      }
      Integer maxAttempts = r.getMaxAttempts();
      if (maxAttempts != null && maxAttempts > 0) {
        long used = submittedCountMap.getOrDefault(r.getId(), 0L);
        if (used >= maxAttempts) {
          r.setStatusTakeQuiz(EStatusTakeQuiz.EXHAUSTED);
          return;
        }
      }
      r.setStatusTakeQuiz(EStatusTakeQuiz.START);
    });
  }

  private void enrichWithUserStatus(List<QuizDetailResponse> responses, String studentId) {
    if (responses == null || responses.isEmpty()) {
      return;
    }

    List<String> quizIds = responses.stream()
        .map(QuizDetailResponse::getId)
        .filter(Objects::nonNull)
        .toList();

    if (quizIds.isEmpty()) {
      responses.forEach(r -> {
        r.setStatusTakeQuiz(EStatusTakeQuiz.START);
        r.setUserStatus(QuizUserStatusResponse.builder()
            .hasAttempted(false)
            .attemptsCount(0)
            .canAttempt(true)
            .build());
      });
      return;
    }

    Set<String> inProgressSet = Set.copyOf(
        quizAttemptRepository.findQuizIdsWithInProgressAttempt(quizIds, studentId));

    List<QuizAttempt> submittedAttempts =
        quizAttemptRepository.findSubmittedAttemptsWithScoreForQuizIds(quizIds, studentId);

    Map<String, List<QuizAttempt>> byQuiz = submittedAttempts.stream()
        .filter(a -> a.getQuizId() != null)
        .collect(Collectors.groupingBy(QuizAttempt::getQuizId));

    responses.forEach(r -> {
      List<QuizAttempt> attempts = byQuiz.getOrDefault(r.getId(), List.of());
      int count = attempts.size();
      BigDecimal highest = attempts.stream()
          .map(QuizAttempt::getScore)
          .filter(Objects::nonNull)
          .max(Comparator.naturalOrder())
          .orElse(null);
      boolean isPassed = attempts.stream().anyMatch(a -> Boolean.TRUE.equals(a.getIsPassed()));
      boolean hasAttempted = count > 0 || inProgressSet.contains(r.getId());
      Integer maxAttempts = r.getMaxAttempts();
      Integer attemptsLeft = (maxAttempts != null && maxAttempts > 0)
          ? Math.max(0, maxAttempts - count) : null;
      boolean canAttempt = !inProgressSet.contains(r.getId())
          && (maxAttempts == null || maxAttempts <= 0 || count < maxAttempts);

      r.setUserStatus(QuizUserStatusResponse.builder()
          .hasAttempted(hasAttempted)
          .attemptsCount(count)
          .attemptsLeft(attemptsLeft)
          .highestScore(highest)
          .isPassed(isPassed)
          .canAttempt(canAttempt)
          .build());

      if (inProgressSet.contains(r.getId())) {
        r.setStatusTakeQuiz(EStatusTakeQuiz.CONTINUE);
      } else if (maxAttempts != null && maxAttempts > 0 && count >= maxAttempts) {
        r.setStatusTakeQuiz(EStatusTakeQuiz.EXHAUSTED);
      } else {
        r.setStatusTakeQuiz(EStatusTakeQuiz.START);
      }
    });
  }

  private RoadMap validateTeacherRoadmapAccess(String roadmapId, String teacherId) {
    if (!StringUtils.hasText(roadmapId)) {
      throw new AppException(ErrorCode.QUIZ_ROADMAP_REQUIRED);
    }

    RoadMap roadMap = getRoadMapById(roadmapId);

    boolean isOwner = Objects.equals(roadMap.getOwnerId(), teacherId);
    boolean hasTeacherEditAccess = roadMap.getPermissions() != null && roadMap.getPermissions().stream()
        .anyMatch(permission -> matchesTeacherEditAccess(permission, teacherId));

    if (!isOwner && !hasTeacherEditAccess) {
      throw new AppException(ErrorCode.ACCESS_DENIED);
    }

    return roadMap;
  }

  private RoadMap getRoadMapById(String roadmapId) {
    return roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)
        .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_FOUND));
  }

  private boolean matchesTeacherEditAccess(RoadMapAccessPermission permission, String teacherId) {
    if (permission == null || !Objects.equals(permission.getUserId(), teacherId)) {
      return false;
    }

    boolean teacherRole = permission.getRole() == ERole.TEACHER;
    boolean editPermission = permission.getPermission() == ERoadMapPermission.EDIT
        || permission.getPermission() == ERoadMapPermission.OWNER;

    return teacherRole && editPermission;
  }

  private void validateNodeScope(String nodeId, RoadMap roadMap) {
    if (!StringUtils.hasText(nodeId)) {
      return;
    }

    if (roadmapContainsNode(roadMap, nodeId)) {
      return;
    }

    if (nodeExistsAnywhere(nodeId)) {
      throw new AppException(ErrorCode.QUIZ_NODE_ROADMAP_MISMATCH);
    }

    throw new AppException(ErrorCode.QUIZ_NODE_NOT_FOUND);
  }

  private boolean nodeExistsAnywhere(String nodeId) {
    return roadMapRepository.existsByNodes_NodeIdAndIsDeletedFalse(nodeId);
  }

  private boolean roadmapContainsNode(RoadMap roadMap, String nodeId) {
    return roadMap.getNodes() != null && roadMap.getNodes().stream()
        .filter(Objects::nonNull)
        .map(Node::getNodeId)
        .anyMatch(nodeId::equals);
  }

  private void enrichWithRoadmapName(QuizDetailResponse response, String roadmapId) {
    if (response == null || !StringUtils.hasText(roadmapId)) {
      return;
    }

    String roadmapName = roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)
        .map(RoadMap::getName)
        .orElse("");
    response.setRoadmapName(roadmapName);
  }

  @Override
  @Transactional(readOnly = true)
  public List<QuizDetailResponse> getVisibleQuizzesByNode(String nodeId, String studentId) {
    log.info("Getting visible quizzes for node: {}", nodeId);

    List<RoadMap> accessibleRoadmaps = getAccessibleStudentRoadmaps(studentId);
    List<RoadMap> scopedRoadmaps = resolveStudentScopedRoadmaps(accessibleRoadmaps, null, nodeId);
    List<Quiz> quizzes = getRoadmapScopedQuizzes(scopedRoadmaps, true).stream()
        .filter(quiz -> Objects.equals(quiz.getNodeId(), nodeId))
        .toList();

    List<QuizDetailResponse> responses = quizzes.stream()
        .map(quizMapper::toDetailResponse)
        .collect(Collectors.toList());
    enrichWithRoadmapNames(responses, quizzes);
    enrichWithUserStatus(responses, studentId);
    return responses;
  }

  @Override
  @Transactional(readOnly = true)
  public List<QuizDetailResponse> getVisibleQuizzesByNode(
      String nodeId, String studentId, String roadmapId, String allocationId, String roadmapVersionId) {
    if (!StringUtils.hasText(allocationId)) {
      if (StringUtils.hasText(roadmapId)) {
        List<RoadMap> scopedRoadmaps = resolveStudentScopedRoadmaps(
            getAccessibleStudentRoadmaps(studentId), roadmapId, null);
        if (scopedRoadmaps.isEmpty()) return List.of();
        var published = roadmapVersionService.getCurrent(roadmapId);
        boolean nodeExists = published.nodes() != null && published.nodes().stream()
            .filter(Objects::nonNull).map(Node::getNodeId).anyMatch(nodeId::equals);
        if (!nodeExists) throw new AppException(ErrorCode.QUIZ_NODE_NOT_FOUND);
        List<Quiz> publishedQuizzes = getPublishedQuizAssets(roadmapId, null, studentId, nodeId);
        List<QuizDetailResponse> responses = publishedQuizzes.stream()
            .map(quizMapper::toDetailResponse).toList();
        responses.forEach(response -> response.setRoadmapName(published.name()));
        enrichWithStatusTakeQuiz(responses, studentId);
        return responses;
      }
      return getVisibleQuizzesByNode(nodeId, studentId);
    }
    if (!StringUtils.hasText(roadmapId)) {
      throw new AppException(ErrorCode.INVALID_REQUEST);
    }

    var allocation = StringUtils.hasText(roadmapVersionId)
        ? classRoadmapAllocationService.requireHistoricalLearnerVersion(
            allocationId, roadmapId, roadmapVersionId, studentId)
        : classRoadmapAllocationService.requireLearnerAllocationForRoadmap(
            allocationId, roadmapId, studentId);
    var historical = StringUtils.hasText(roadmapVersionId);
    var published = historical
        ? roadmapVersionService.getVersion(roadmapId, roadmapVersionId)
        : null;
    var current = historical ? null : roadmapVersionService.getCurrent(roadmapId);
    String publishedName = historical ? published.getName() : current.name();
    List<Node> publishedNodes = historical ? published.getNodes() : current.nodes();
    boolean nodeExistsInVersion = publishedNodes != null && publishedNodes.stream()
        .filter(Objects::nonNull)
        .map(Node::getNodeId)
        .anyMatch(nodeId::equals);
    if (!nodeExistsInVersion) {
      throw new AppException(ErrorCode.QUIZ_NODE_NOT_FOUND);
    }

    RoadMap publishedRoadmap = roadmapFromPublishedVersion(roadmapId, publishedName, publishedNodes);
    List<Quiz> visibleQuizzes = historical
        ? getRoadmapScopedQuizzes(List.of(publishedRoadmap), true).stream()
            .filter(quiz -> Objects.equals(quiz.getNodeId(), nodeId)).toList()
        : getPublishedQuizAssets(roadmapId, allocationId, studentId, nodeId);
    List<QuizDetailResponse> responses = visibleQuizzes.stream()
        .map(quizMapper::toDetailResponse)
        .toList();
    responses.forEach(response -> response.setRoadmapName(publishedName));
    enrichWithStatusTakeQuiz(responses, studentId);
    return responses;
  }

  private List<Quiz> getPublishedQuizAssets(String roadmapId, String allocationId, String studentId, String nodeId) {
    var current = roadmapVersionService.getCurrent(roadmapId);
    Map<String, Quiz> assetsById = new LinkedHashMap<>();
    List<ClassActivityPlacement> placements = List.of();
    if (StringUtils.hasText(allocationId)) {
      placements = classActivityPlacementService.listForLearner(
          classRoadmapAllocationService.requireLearnerAllocationForRoadmap(allocationId, roadmapId, studentId).getClassId(),
          allocationId, studentId);
    }
    java.util.Set<String> overridden = placements.stream().filter(ClassActivityPlacement::isOverridesSharedActivity)
        .map(ClassActivityPlacement::getLogicalActivityId).collect(java.util.stream.Collectors.toSet());
    if (current.attachments() != null) {
      current.attachments().stream()
          .filter(item -> item.getAssetType() == RoadmapActivityAttachment.AssetType.QUIZ)
          .filter(item -> !overridden.contains(item.getLogicalActivityId()))
          .filter(item -> activityMatchesNode(item.getScope(), item.getNodeId(), nodeId))
          .forEach(item -> quizRepository.findByIdAndNotDeleted(item.getAssetId()).ifPresent(asset -> {
            asset.setRoadmapId(roadmapId);
            asset.setNodeId(item.getScope() == RoadmapActivityAttachment.Scope.NODE ? item.getNodeId() : null);
            assetsById.put(asset.getId(), asset);
          }));
    }
    placements.stream()
        .filter(item -> item.getAssetType() == RoadmapActivityAttachment.AssetType.QUIZ)
        .filter(item -> activityMatchesNode(item.getScope(), item.getNodeId(), nodeId))
        .forEach(item -> quizRepository.findByIdAndNotDeleted(item.getAssetId()).ifPresent(asset -> {
          asset.setRoadmapId(roadmapId);
          asset.setNodeId(item.getScope() == RoadmapActivityAttachment.Scope.NODE ? item.getNodeId() : null);
          assetsById.put(asset.getId(), asset);
        }));
    LocalDateTime now = LocalDateTime.now();
    return assetsById.values().stream()
        .filter(asset -> asset.getStartDate() == null || !asset.getStartDate().isAfter(now))
        .filter(asset -> asset.getEndDate() == null || !asset.getEndDate().isBefore(now))
        .toList();
  }

  private boolean activityMatchesNode(RoadmapActivityAttachment.Scope scope, String attachedNodeId, String requestedNodeId) {
    if (!StringUtils.hasText(requestedNodeId)) return true;
    return scope == RoadmapActivityAttachment.Scope.NODE && Objects.equals(attachedNodeId, requestedNodeId);
  }

  private RoadMap roadmapFromPublishedVersion(String roadmapId, String name, List<Node> nodes) {
    RoadMap roadmap = RoadMap.builder().name(name).nodes(nodes).build();
    roadmap.setId(roadmapId);
    return roadmap;
  }

  private List<RoadMap> getAccessibleStudentRoadmaps(String studentId) {
    return roadMapRepository.findByPermissions_UserIdAndIsDeletedFalse(studentId).stream()
        .filter(roadMap -> !Boolean.TRUE.equals(roadMap.getIsDeleted()))
        .toList();
  }

  private List<RoadMap> resolveStudentScopedRoadmaps(List<RoadMap> accessibleRoadmaps, String roadmapId, String nodeId) {
    if (StringUtils.hasText(roadmapId)) {
      RoadMap roadmap = getRoadMapById(roadmapId);
      boolean hasAccess = roadmap.getScope() == EAccessStatusRoadmap.PUBLIC
          || accessibleRoadmaps.stream().anyMatch(item -> Objects.equals(item.getId(), roadmapId));
      if (!hasAccess) {
        throw new AppException(ErrorCode.ACCESS_DENIED);
      }
      if (StringUtils.hasText(nodeId)) {
        validateNodeScope(nodeId, roadmap);
      }
      return List.of(roadmap);
    }

    if (!StringUtils.hasText(nodeId)) {
      return accessibleRoadmaps;
    }

    List<RoadMap> roadmapsWithNode = accessibleRoadmaps.stream()
        .filter(roadMap -> roadmapContainsNode(roadMap, nodeId))
        .toList();

    if (!roadmapsWithNode.isEmpty()) {
      return roadmapsWithNode;
    }

    if (nodeExistsAnywhere(nodeId)) {
      throw new AppException(ErrorCode.ACCESS_DENIED);
    }

    throw new AppException(ErrorCode.QUIZ_NODE_NOT_FOUND);
  }

  private List<Quiz> getRoadmapScopedQuizzes(List<RoadMap> roadmaps, boolean visibleOnly) {
    if (roadmaps == null || roadmaps.isEmpty()) {
      return List.of();
    }

    List<String> roadmapIds = roadmaps.stream()
        .map(RoadMap::getId)
        .filter(StringUtils::hasText)
        .distinct()
        .toList();
    List<String> nodeIds = extractNodeIds(roadmaps);

    List<Quiz> scopedQuizzes = new ArrayList<>();
    if (visibleOnly) {
      scopedQuizzes.addAll(quizRepository.findByRoadmapIdInAndDeletedFalseAndVisibleTrue(roadmapIds));
      if (!nodeIds.isEmpty()) {
        scopedQuizzes.addAll(quizRepository.findByNodeIdInAndDeletedFalseAndVisibleTrue(nodeIds));
      }
    } else {
      scopedQuizzes.addAll(quizRepository.findByRoadmapIdInAndDeletedFalse(roadmapIds));
      if (!nodeIds.isEmpty()) {
        scopedQuizzes.addAll(quizRepository.findByNodeIdInAndDeletedFalse(nodeIds));
      }
    }

    Map<String, List<String>> roadmapIdsByNodeId = buildRoadmapIdsByNodeId(roadmaps);
    LocalDateTime now = LocalDateTime.now();

    return scopedQuizzes.stream()
        .filter(quiz -> !visibleOnly || isQuizCurrentlyAvailable(quiz, now))
        .map(quiz -> resolveQuizScope(quiz, roadmapIdsByNodeId))
        .filter(Objects::nonNull)
        .collect(Collectors.toMap(Quiz::getId, quiz -> quiz, (left, right) -> left, LinkedHashMap::new))
        .values()
        .stream()
        .toList();
  }

  private Map<String, List<String>> buildRoadmapIdsByNodeId(List<RoadMap> roadmaps) {
    return roadmaps.stream()
        .flatMap(roadMap -> Optional.ofNullable(roadMap.getNodes()).orElse(List.of()).stream()
            .filter(Objects::nonNull)
            .map(Node::getNodeId)
            .filter(StringUtils::hasText)
            .map(nodeId -> Map.entry(nodeId, roadMap.getId())))
        .collect(Collectors.groupingBy(Map.Entry::getKey,
            Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
  }

  private List<String> extractNodeIds(List<RoadMap> roadmaps) {
    return roadmaps.stream()
        .flatMap(roadMap -> Optional.ofNullable(roadMap.getNodes()).orElse(List.of()).stream())
        .filter(Objects::nonNull)
        .map(Node::getNodeId)
        .filter(StringUtils::hasText)
        .distinct()
        .toList();
  }

  private boolean isQuizCurrentlyAvailable(Quiz quiz, LocalDateTime now) {
    if (!Boolean.TRUE.equals(quiz.getVisible())) {
      return false;
    }
    if (quiz.getStartDate() != null && now.isBefore(quiz.getStartDate())) {
      return false;
    }
    return quiz.getEndDate() == null || !now.isAfter(quiz.getEndDate());
  }

  private Quiz resolveQuizScope(Quiz quiz, Map<String, List<String>> roadmapIdsByNodeId) {
    if (quiz == null) {
      return null;
    }
    String resolvedRoadmapId = resolveRoadmapId(quiz, roadmapIdsByNodeId);
    if (!StringUtils.hasText(resolvedRoadmapId)) {
      return null;
    }
    quiz.setRoadmapId(resolvedRoadmapId);
    return quiz;
  }

  private String resolveRoadmapId(Quiz quiz, Map<String, List<String>> roadmapIdsByNodeId) {
    if (quiz == null) {
      return null;
    }
    if (StringUtils.hasText(quiz.getRoadmapId())) {
      return quiz.getRoadmapId();
    }
    if (!StringUtils.hasText(quiz.getNodeId())) {
      return null;
    }

    List<String> roadmapIds = roadmapIdsByNodeId.getOrDefault(quiz.getNodeId(), List.of()).stream()
        .distinct()
        .toList();
    return roadmapIds.size() == 1 ? roadmapIds.getFirst() : null;
  }

  private void enrichWithTeacherNames(List<QuizDetailResponse> responses) {
    if (responses == null || responses.isEmpty()) {
      return;
    }
    List<String> teacherIds = responses.stream()
        .map(QuizDetailResponse::getTeacherId)
        .filter(Objects::nonNull)
        .distinct()
        .toList();
    if (teacherIds.isEmpty()) {
      return;
    }
    try {
      Map<String, UserProfileData> profiles = profileGrpcClient.getUserProfiles(teacherIds);
      responses.forEach(r -> {
        if (r.getTeacherId() != null) {
          UserProfileData profile = profiles.get(r.getTeacherId());
          if (profile != null) {
            r.setTeacherName(profile.getDisplayName());
          }
        }
      });
    } catch (Exception e) {
      log.warn("Failed to enrich quiz teacher names: {}", e.getMessage());
    }
  }

  private void enrichWithRoadmapNames(List<QuizDetailResponse> responses, List<Quiz> quizzes) {
    if (responses == null || responses.isEmpty() || quizzes == null || quizzes.isEmpty()) {
      return;
    }

    // Fetch only the roadmaps relevant to this (already paginated) quiz batch instead of
    // scanning the whole RoadMap collection: directly-referenced roadmaps + roadmaps that
    // contain the nodes of node-scoped quizzes.
    List<String> directRoadmapIds = quizzes.stream()
        .map(Quiz::getRoadmapId)
        .filter(StringUtils::hasText)
        .distinct()
        .toList();
    List<String> nodeIds = quizzes.stream()
        .filter(quiz -> !StringUtils.hasText(quiz.getRoadmapId()))
        .map(Quiz::getNodeId)
        .filter(StringUtils::hasText)
        .distinct()
        .toList();

    Map<String, RoadMap> roadmapById = new LinkedHashMap<>();
    if (!directRoadmapIds.isEmpty()) {
      roadMapRepository.findAllById(directRoadmapIds).forEach(roadMap -> roadmapById.put(roadMap.getId(), roadMap));
    }
    if (!nodeIds.isEmpty()) {
      roadMapRepository.findByNodes_NodeIdInAndIsDeletedFalse(nodeIds)
          .forEach(roadMap -> roadmapById.putIfAbsent(roadMap.getId(), roadMap));
    }

    List<RoadMap> activeRoadmaps = roadmapById.values().stream()
        .filter(roadMap -> !Boolean.TRUE.equals(roadMap.getIsDeleted()))
        .toList();
    if (activeRoadmaps.isEmpty()) {
      return;
    }

    Map<String, List<String>> roadmapIdsByNodeId = buildRoadmapIdsByNodeId(activeRoadmaps);
    Map<String, String> roadmapNames = new HashMap<>();
    activeRoadmaps.forEach(roadMap -> roadmapNames.put(roadMap.getId(), roadMap.getName()));

    for (int i = 0; i < responses.size() && i < quizzes.size(); i++) {
      Quiz quiz = quizzes.get(i);
      QuizDetailResponse response = responses.get(i);
      String roadmapId = resolveRoadmapId(quiz, roadmapIdsByNodeId);
      if (StringUtils.hasText(roadmapId)) {
        response.setRoadmapId(roadmapId);
        response.setRoadmapName(roadmapNames.getOrDefault(roadmapId, ""));
      }
    }
  }
}
