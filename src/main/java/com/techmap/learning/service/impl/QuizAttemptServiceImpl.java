package com.techmap.learning.service.impl;

import com.techmap.learning.entity.AttemptAnswer;
import com.techmap.learning.entity.Option;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.enums.QuestionType;
import com.techmap.learning.dto.request.AnswerSubmission;
import com.techmap.learning.dto.request.AutoSaveAttemptRequest;
import com.techmap.learning.dto.request.SubmitQuizRequest;
import com.techmap.learning.dto.response.GetQuizAttemptActiveResponse;
import com.techmap.learning.dto.response.QuizAttemptResponse;
import com.techmap.learning.dto.response.QuizAttemptStatusResponse;
import com.techmap.learning.dto.response.QuizAttemptSummaryResponse;
import com.techmap.learning.dto.response.QuizStatisticsResponse;
import com.techmap.learning.exception.AppException;
import com.techmap.learning.exception.ErrorCode;
import com.techmap.learning.mapper.QuizAttemptMapper;
import com.techmap.learning.repository.QuizAttemptRepository;
import com.techmap.learning.repository.QuizRepository;
import com.techmap.learning.service.QuizAttemptService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Implementation of QuizAttemptService for managing quiz attempts.
 */
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class QuizAttemptServiceImpl implements QuizAttemptService {

  private static final BigDecimal TOTAL_QUIZ_SCORE = BigDecimal.valueOf(100);
  private static final BigDecimal DEFAULT_PASSING_SCORE = BigDecimal.valueOf(50);

  QuizRepository quizRepository;
  QuizAttemptRepository quizAttemptRepository;
  QuizAttemptMapper quizAttemptMapper;
  com.techmap.classes.AllocationLearningAccess allocationAccess;
  org.springframework.beans.factory.ObjectProvider<com.techmap.classes.StudyEvidenceService> studyEvidence;

  @Override
  @Transactional
  public QuizAttemptResponse startAttempt(String quizId, String studentId, String studentName) {
    log.info("Starting quiz attempt for student: {} on quiz: {}", studentId, quizId);

    // 1. Validate quiz exists and is visible
    Quiz quiz = findQuizById(quizId);
    validateQuizAvailability(quiz);

    // 2. Check availability window
    validateQuizDateRange(quiz);

    // 3. Check max attempts not exceeded
    validateMaxAttempts(quiz, studentId);

    // 4. Check no in-progress attempt exists
    validateNoInProgressAttempt(quizId, studentId);

    // 5. Create new attempt
    int attemptNumber = quizAttemptRepository.countByQuizIdAndStudentId(quizId, studentId) + 1;

    QuizAttempt attempt = QuizAttempt.builder()
        .studentId(studentId)
        .studentName(studentName)
        .attemptNumber(attemptNumber)
        .startedAt(LocalDateTime.now())
        .build();
    attempt.setQuiz(quiz);

    QuizAttempt savedAttempt = quizAttemptRepository.save(attempt);
    log.info("Quiz attempt created with ID: {} (attempt #{})", savedAttempt.getId(), attemptNumber);

    // Return response without answers (student view for taking quiz)
    return quizAttemptMapper.toResponse(savedAttempt, false);
  }

  @Override
  @Transactional
  public QuizAttemptResponse submitAttempt(String attemptId, SubmitQuizRequest request, String studentId) {
    log.info("Submitting quiz attempt: {} by student: {}", attemptId, studentId);

    // 1. Find and validate attempt
    QuizAttempt attempt = findAttemptById(attemptId);

    // 2. Validate ownership
    validateAttemptOwnership(attempt, studentId);

    // 3. Validate not already submitted
    validateNotAlreadySubmitted(attempt);
    if (attempt.getQuiz().getScope() != null) allocationAccess.check(attempt.getQuiz().getScope(), "QUIZ", studentId, true);
    if (attempt.getQuiz().getScope() != null && isAttemptExpired(attempt)) throw new AppException(ErrorCode.ATTEMPT_EXPIRED);

    // 4. Get quiz questions for evaluation
    Quiz quiz = attempt.getQuiz();
    List<Question> questions = (quiz.getQuestions() == null ? List.<Question>of() : quiz.getQuestions()).stream()
        .filter(q -> !Boolean.TRUE.equals(q.getDeleted()))
        .toList();

    for (Question question : questions) {
      if (!Boolean.TRUE.equals(question.getRequiredBeforeSubmit())) continue;
      boolean answered = request.getAnswers().stream().anyMatch(answer -> question.getId().equals(answer.getQuestionId())
          && (question.getQuestionType() == QuestionType.SHORT_ANSWER
              ? answer.getTextAnswer() != null && !answer.getTextAnswer().isBlank()
              : answer.getSelectedOptionId() != null && question.getOptions().stream().anyMatch(o -> !Boolean.TRUE.equals(o.getDeleted()) && o.getId().equals(answer.getSelectedOptionId()))));
      if (!answered) throw new AppException(ErrorCode.INVALID_REQUEST);
    }

    // Create a map for quick lookup
    Map<String, Question> questionMap = questions.stream()
        .collect(Collectors.toMap(Question::getId, Function.identity()));

    // 5. Evaluate each answer and create AttemptAnswer records
    int correctCount = 0;
    java.util.Set<String> answered = new java.util.HashSet<>();
    for (AnswerSubmission submission : request.getAnswers()) {
      if (!answered.add(submission.getQuestionId())) throw new AppException(ErrorCode.INVALID_REQUEST);
      Question question = questionMap.get(submission.getQuestionId());
      if (question == null) {
        if (quiz.getScope() != null) throw new AppException(ErrorCode.INVALID_REQUEST);
        log.warn("Question not found for submission: {}", submission.getQuestionId());
        continue;
      }

      boolean isCorrect = evaluateAnswer(question, submission);
      if (isCorrect) {
        correctCount++;
      }

      AttemptAnswer answer = AttemptAnswer.builder()
          .attempt(attempt)
          .question(question)
          .selectedOption(findSelectedOption(question, submission.getSelectedOptionId()))
          .textAnswer(submission.getTextAnswer())
          .isCorrect(isCorrect)
          .build();

      attempt.addAnswer(answer);
    }

    // 6. Calculate score on a fixed 100-point scale.
    // Each question contributes an equal share: 100 / totalQuestions.
    int totalQuestions = questions.size();
    BigDecimal score = BigDecimal.ZERO;
    if (totalQuestions > 0) {
      BigDecimal scorePerQuestion = TOTAL_QUIZ_SCORE
          .divide(BigDecimal.valueOf(totalQuestions), 2, RoundingMode.HALF_UP);
      score = scorePerQuestion.multiply(BigDecimal.valueOf(correctCount))
          .setScale(2, RoundingMode.HALF_UP);

      if (correctCount == totalQuestions) {
        score = TOTAL_QUIZ_SCORE;
      }
    }

    // 7. Determine pass/fail using the default passing score of 100.
    boolean isPassed = score.compareTo(DEFAULT_PASSING_SCORE) >= 0;

    // 8. Calculate completion time
    LocalDateTime now = LocalDateTime.now();
    int completionTimeSeconds = (int) ChronoUnit.SECONDS.between(attempt.getStartedAt(), now);

    // 9. Update attempt
    attempt.setScore(score);
    attempt.setIsPassed(isPassed);
    attempt.setCompletionTimeSeconds(completionTimeSeconds);
    attempt.setSubmittedAt(now);
    attempt.setAutoSubmitted(false);
    if (quiz.getScope() != null) {
      var deadline = allocationAccess.deadline(quiz.getScope(), quiz.getNodeId(), studentId);
      attempt.setEffectiveDeadline(deadline);
      attempt.setLate(deadline != null && java.time.Instant.now().isAfter(deadline));
      // D01/D02 are OPEN: raw quiz score is not a node-completion decision.
      attempt.setIsPassed(isPassed);
    }

    QuizAttempt savedAttempt = quizAttemptRepository.save(attempt);
    log.info("Quiz attempt submitted. Score: {}, Passed: {}", score, isPassed);

    // Return response with answers (for review)
    return quizAttemptMapper.toResponse(savedAttempt, true);
  }

  @Override
  @Transactional(readOnly = true)
  public QuizAttemptResponse getAttemptById(String attemptId, String userId, boolean isTeacher) {
    log.info("Getting attempt: {} for user: {} (isTeacher: {})", attemptId, userId, isTeacher);

    QuizAttempt attempt = findAttemptById(attemptId);

    // Validate access: own attempt takes priority over teacher role
    // (dual-role users who took the quiz as a student must still see their result)
    boolean isOwnAttempt = attempt.getStudentId().equals(userId);
    boolean isQuizOwner = isTeacher && attempt.getQuiz().getTeacherId().equals(userId);
    if (!isOwnAttempt && !isQuizOwner) {
      throw new AppException(ErrorCode.ACCESS_DENIED);
    }

    return quizAttemptMapper.toResponse(attempt, attempt.getSubmittedAt() != null);
  }

  @Override
  @Transactional(readOnly = true)
  public List<QuizAttemptSummaryResponse> getStudentAttemptsForQuiz(String quizId, String studentId) {
    log.info("Getting attempts for quiz: {} by student: {}", quizId, studentId);

    List<QuizAttempt> attempts = quizAttemptRepository.findByQuizIdAndStudentId(quizId, studentId);
    for (var attempt : attempts) if (attempt.getQuiz().getScope() != null)
      allocationAccess.check(attempt.getQuiz().getScope(), "QUIZ", studentId, false);
    return attempts.stream()
        .map(quizAttemptMapper::toSummaryResponse)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public Page<QuizAttemptSummaryResponse> getAllStudentAttempts(String studentId, Pageable pageable) {
    log.info("Getting all attempts for student: {}", studentId);

    Page<QuizAttempt> attempts = quizAttemptRepository.findByStudentId(studentId, pageable);
    return attempts.map(quizAttemptMapper::toSummaryResponse);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<QuizAttemptSummaryResponse> getQuizAttempts(String quizId, String teacherId, Pageable pageable) {
    log.info("Getting all attempts for quiz: {} by teacher: {}", quizId, teacherId);

    // Validate quiz exists and teacher owns it
    Quiz quiz = findQuizById(quizId);
    validateQuizOwnership(quiz, teacherId);

    Page<QuizAttempt> attempts = quizAttemptRepository.findByQuizId(quizId, pageable);
    return attempts.map(quizAttemptMapper::toSummaryResponse);
  }

  @Override
  @Transactional(readOnly = true)
  public QuizStatisticsResponse getQuizStatistics(String quizId, String teacherId) {
    log.info("Getting statistics for quiz: {} by teacher: {}", quizId, teacherId);

    // Validate quiz exists and teacher owns it
    Quiz quiz = findQuizById(quizId);
    validateQuizOwnership(quiz, teacherId);

    // Get all attempts for the quiz
    Page<QuizAttempt> attemptPage = quizAttemptRepository.findByQuizId(quizId, Pageable.unpaged());
    List<QuizAttempt> attempts = attemptPage.getContent();

    // Filter to only submitted attempts for statistics
    List<QuizAttempt> submittedAttempts = attempts.stream()
        .filter(a -> a.getSubmittedAt() != null)
        .toList();

    // Calculate statistics
    int totalAttempts = attempts.size();
    int submittedCount = submittedAttempts.size();
    int uniqueStudents = (int) attempts.stream()
        .map(QuizAttempt::getStudentId)
        .distinct()
        .count();

    int passCount = (int) submittedAttempts.stream()
        .filter(a -> Boolean.TRUE.equals(a.getIsPassed()))
        .count();
    int failCount = submittedCount - passCount;

    BigDecimal passRate = BigDecimal.ZERO;
    BigDecimal averageScore = BigDecimal.ZERO;
    Integer averageCompletionTime = null;
    BigDecimal highestScore = null;
    BigDecimal lowestScore = null;

    if (submittedCount > 0) {
      passRate = BigDecimal.valueOf(passCount)
          .multiply(BigDecimal.valueOf(100))
          .divide(BigDecimal.valueOf(submittedCount), 2, RoundingMode.HALF_UP);

      averageScore = submittedAttempts.stream()
          .map(QuizAttempt::getScore)
          .filter(s -> s != null)
          .reduce(BigDecimal.ZERO, BigDecimal::add)
          .divide(BigDecimal.valueOf(submittedCount), 2, RoundingMode.HALF_UP);

      averageCompletionTime = (int) submittedAttempts.stream()
          .map(QuizAttempt::getCompletionTimeSeconds)
          .filter(t -> t != null)
          .mapToInt(Integer::intValue)
          .average()
          .orElse(0);

      highestScore = submittedAttempts.stream()
          .map(QuizAttempt::getScore)
          .filter(s -> s != null)
          .max(BigDecimal::compareTo)
          .orElse(null);

      lowestScore = submittedAttempts.stream()
          .map(QuizAttempt::getScore)
          .filter(s -> s != null)
          .min(BigDecimal::compareTo)
          .orElse(null);
    }

    return QuizStatisticsResponse.builder()
        .quizId(quiz.getId())
        .quizTitle(quiz.getTitle())
        .totalAttempts(totalAttempts)
        .submittedAttempts(submittedCount)
        .uniqueStudents(uniqueStudents)
        .passCount(passCount)
        .failCount(failCount)
        .passRate(passRate)
        .averageScore(averageScore)
        .averageCompletionTimeSeconds(averageCompletionTime)
        .averageCompletionTime(formatCompletionTime(averageCompletionTime))
        .highestScore(highestScore)
        .lowestScore(lowestScore)
        .build();
  }

  // ==================== New Frontend-Aligned Methods ====================

  @Override
  @Transactional
  public GetQuizAttemptActiveResponse getActiveAttempt(String quizId, String studentId) {
    log.info("Checking active attempt for quiz: {} student: {}", quizId, studentId);

    Optional<QuizAttempt> inProgress = quizAttemptRepository.findInProgressAttempt(quizId, studentId);

    if (inProgress.isPresent()) {
      QuizAttempt attempt = inProgress.get();
      if (attempt.getQuiz().getScope() != null) allocationAccess.check(attempt.getQuiz().getScope(), "QUIZ", studentId, false);
      // Check if attempt has expired based on duration
      if (isAttemptExpired(attempt)) {
        log.info("Active attempt {} has expired, auto-submitting with score=0", attempt.getId());
        autoSubmitExpiredAttempt(attempt);
        return quizAttemptMapper.toActiveResponseNew();
      }
      log.info("Found active attempt: {}", attempt.getId());
      return quizAttemptMapper.toActiveResponseResume(attempt);
    }

    return quizAttemptMapper.toActiveResponseNew();
  }

  @Override
  @Transactional
  public GetQuizAttemptActiveResponse getActiveAttemptById(String attemptId, String studentId) {
    log.info("Checking active attempt by ID: {} for student: {}", attemptId, studentId);

    QuizAttempt attempt = findAttemptById(attemptId);
    validateAttemptOwnership(attempt, studentId);

    // Already submitted
    if (attempt.getSubmittedAt() != null) {
      log.info("Attempt {} is already submitted, treating as START", attemptId);
      return quizAttemptMapper.toActiveResponseNew();
    }

    // Expired — auto-submit with score=0
    if (isAttemptExpired(attempt)) {
      log.info("Attempt {} has expired, auto-submitting with score=0", attemptId);
      autoSubmitExpiredAttempt(attempt);
      return quizAttemptMapper.toActiveResponseNew();
    }

    // Still in progress
    log.info("Attempt {} is still active, returning CONTINUE", attemptId);
    return quizAttemptMapper.toActiveResponseResume(attempt);
  }

  @Override
  @Transactional
  public QuizAttemptStatusResponse startAttemptWithQuestions(String quizId, String studentId, String studentName) {
    log.info("Starting quiz attempt (with questions) for student: {} on quiz: {}", studentId, quizId);

    // 1. Validate quiz exists and is visible
    Quiz quiz = findQuizById(quizId);
    validateQuizAvailability(quiz);

    // 2. Check availability window
    validateQuizDateRange(quiz);

    return startResolvedQuiz(quiz, studentId, studentName);
  }

  /** Uses the same attempt/resume engine with a server-resolved immutable publication. */
  @Transactional
  public QuizAttemptStatusResponse startScopedAttempt(com.techmap.learning.entity.LearningScope scope, String studentId, String studentName) {
    var evidence = studyEvidence.getIfAvailable();
    if (evidence != null) evidence.assertQuizReady(scope, studentId);
    return startResolvedQuiz(allocationAccess.quiz(scope, studentId), studentId, studentName);
  }

  private QuizAttemptStatusResponse startResolvedQuiz(Quiz quiz, String studentId, String studentName) {
    String quizId = quiz.getId();

    // 3. If an in-progress attempt exists and is still valid, return it (continue)
    Optional<QuizAttempt> existingAttempt = quizAttemptRepository.findInProgressAttempt(quizId, studentId);
    if (existingAttempt.isPresent()) {
      QuizAttempt active = existingAttempt.get();
      if (!isAttemptExpired(active)) {
        log.info("Returning existing in-progress attempt: {} for continue", active.getId());
        return quizAttemptMapper.toAttemptStatusResponse(active);
      }
      // Attempt expired — auto-submit it so the student can start fresh
      log.info("In-progress attempt {} has expired, auto-submitting", active.getId());
      active.setSubmittedAt(quiz.getDurationMinutes() != null
          ? active.getStartedAt().plusMinutes(quiz.getDurationMinutes())
          : LocalDateTime.now());
      active.setScore(BigDecimal.ZERO);
      active.setAutoSubmitted(true);
      active.setIsPassed(false);
      if (quiz.getScope() != null) active.setIsPassed(null);
      quizAttemptRepository.save(active);
    }

    // 4. Check max attempts not exceeded
    validateMaxAttempts(quiz, studentId);

    // 5. Create new attempt
    int attemptNumber = quizAttemptRepository.countByQuizIdAndStudentId(quizId, studentId) + 1;

    QuizAttempt attempt = QuizAttempt.builder()
        .studentId(studentId)
        .studentName(studentName)
        .attemptNumber(attemptNumber)
        .startedAt(LocalDateTime.now())
        .currentQuestionIndex(0)
        .build();
    attempt.setQuiz(quiz);

    QuizAttempt savedAttempt = quizAttemptRepository.save(attempt);
    log.info("Quiz attempt created with ID: {} (attempt #{})", savedAttempt.getId(), attemptNumber);

    return quizAttemptMapper.toAttemptStatusResponse(savedAttempt);
  }

  @Override
  @Transactional
  public Map<String, Object> autoSaveAttempt(String attemptId, AutoSaveAttemptRequest request, String studentId) {
    log.info("Auto-saving attempt: {} for student: {}", attemptId, studentId);

    QuizAttempt attempt = findAttemptById(attemptId);
    validateAttemptOwnership(attempt, studentId);
    validateNotAlreadySubmitted(attempt);
    if (attempt.getQuiz().getScope() != null) allocationAccess.check(attempt.getQuiz().getScope(), "QUIZ", studentId, true);

    // Check if attempt has expired
    if (isAttemptExpired(attempt)) {
      log.info("Auto-save rejected: attempt {} has expired", attemptId);
      throw new AppException(ErrorCode.ATTEMPT_EXPIRED);
    }

    // Convert answers list to map format for JSON storage
    Map<String, Object> answersMap = new HashMap<>();
    if (request.getAnswers() != null) {
      for (AutoSaveAttemptRequest.AnswerPayload answer : request.getAnswers()) {
        Map<String, Object> answerData = new HashMap<>();
        answerData.put("questionId", answer.getQuestionId());
        if (answer.getSelectedOptionId() != null) {
          answerData.put("selectedOptionId", answer.getSelectedOptionId());
        }
        if (answer.getSelectedOptionIds() != null) {
          answerData.put("selectedOptionIds", answer.getSelectedOptionIds());
        }
        if (answer.getTextAnswer() != null) {
          answerData.put("textAnswer", answer.getTextAnswer());
        }
        answersMap.put(answer.getQuestionId(), answerData);
      }
    }

    attempt.setSavedAnswersJson(quizAttemptMapper.toJson(answersMap));
    attempt.setFlaggedQuestionIdsJson(quizAttemptMapper.toJson(request.getFlaggedQuestionIds()));

    quizAttemptRepository.save(attempt);

    Map<String, Object> result = new HashMap<>();
    result.put("success", true);
    result.put("savedAt", LocalDateTime.now().toString());
    return result;
  }

  @Override
  @Transactional
  public Map<String, Object> submitAttemptFromFrontend(String attemptId, SubmitQuizRequest request, String studentId) {
    log.info("Submitting attempt (frontend): {} for student: {}", attemptId, studentId);

    // Reuse existing submit logic
    QuizAttemptResponse response = submitAttempt(attemptId, request, studentId);

    Map<String, Object> result = new HashMap<>();
    result.put("success", true);
    result.put("resultId", response.getId());
    return result;
  }

  @Override
  @Transactional(readOnly = true)
  public int getAttemptCount(String quizId, String studentId) {
    for (var a : quizAttemptRepository.findByQuizIdAndStudentId(quizId, studentId))
      if (a.getQuiz().getScope() != null) allocationAccess.check(a.getQuiz().getScope(), "QUIZ", studentId, false);
    return quizAttemptRepository.countByQuizIdAndStudentId(quizId, studentId);
  }

  public List<QuizAttemptSummaryResponse> getScopedClassAttempts(com.techmap.learning.entity.LearningScope scope, String teacherId) {
    allocationAccess.owner(scope, teacherId); allocationAccess.check(scope, "QUIZ", teacherId, false);
    return quizAttemptRepository.findByQuizId(scope.instanceId(), Pageable.unpaged()).stream()
        .map(quizAttemptMapper::toSummaryResponse).toList();
  }

  @Override
  @Transactional(readOnly = true)
  public QuizAttemptStatusResponse getAttemptStatus(String attemptId, String studentId) {
    log.info("Getting attempt status: {} for student: {}", attemptId, studentId);

    QuizAttempt attempt = findAttemptById(attemptId);
    validateAttemptOwnership(attempt, studentId);

    return quizAttemptMapper.toAttemptStatusResponse(attempt);
  }

  // ==================== Private Helper Methods ====================

  private Quiz findQuizById(String quizId) {
    return quizRepository.findByIdAndNotDeleted(quizId)
        .orElseThrow(() -> new AppException(ErrorCode.QUIZ_NOT_FOUND));
  }

  private QuizAttempt findAttemptById(String attemptId) {
    QuizAttempt attempt = quizAttemptRepository.findByIdAndNotDeleted(attemptId)
        .orElseThrow(() -> new AppException(ErrorCode.ATTEMPT_NOT_FOUND));
    if (attempt.getQuiz().getScope() != null) allocationAccess.check(attempt.getQuiz().getScope(), "QUIZ",
        com.techmap.shared.utils.AuthenticationUtil.getUserIdFromToken(), false);
    return attempt;
  }

  private void validateQuizAvailability(Quiz quiz) {
    if (!Boolean.TRUE.equals(quiz.getVisible())) {
      throw new AppException(ErrorCode.QUIZ_NOT_AVAILABLE);
    }
  }

  private void validateQuizDateRange(Quiz quiz) {
    LocalDateTime now = LocalDateTime.now();

    if (quiz.getStartDate() != null && now.isBefore(quiz.getStartDate())) {
      throw new AppException(ErrorCode.QUIZ_NOT_STARTED);
    }

    if (quiz.getEndDate() != null && now.isAfter(quiz.getEndDate())) {
      throw new AppException(ErrorCode.QUIZ_EXPIRED);
    }
  }

  private void validateMaxAttempts(Quiz quiz, String studentId) {
    if (quiz.getMaxAttempts() != null) {
      int attemptCount = quizAttemptRepository.countSubmittedAttempts(quiz.getId(), studentId);
      if (attemptCount >= quiz.getMaxAttempts()) {
        throw new AppException(ErrorCode.MAX_ATTEMPTS_EXCEEDED);
      }
    }
  }

  private void validateNoInProgressAttempt(String quizId, String studentId) {
    Optional<QuizAttempt> inProgressAttempt = quizAttemptRepository.findInProgressAttempt(quizId, studentId);
    if (inProgressAttempt.isPresent()) {
      throw new AppException(ErrorCode.ATTEMPT_IN_PROGRESS);
    }
  }

  private void validateAttemptOwnership(QuizAttempt attempt, String studentId) {
    if (!attempt.getStudentId().equals(studentId)) {
      throw new AppException(ErrorCode.ACCESS_DENIED);
    }
    if (attempt.getQuiz().getScope() != null) allocationAccess.check(attempt.getQuiz().getScope(), "QUIZ", studentId, false);
  }

  private void validateNotAlreadySubmitted(QuizAttempt attempt) {
    if (attempt.getSubmittedAt() != null) {
      throw new AppException(ErrorCode.ATTEMPT_ALREADY_SUBMITTED);
    }
  }

  private void validateQuizOwnership(Quiz quiz, String teacherId) {
    if (!quiz.getTeacherId().equals(teacherId)) {
      throw new AppException(ErrorCode.QUIZ_NOT_OWNED);
    }
  }

  /**
   * Evaluate if a student's answer is correct.
   */
  private boolean evaluateAnswer(Question question, AnswerSubmission submission) {
    QuestionType type = question.getQuestionType();

    return switch (type) {
      case MULTIPLE_CHOICE, TRUE_FALSE -> evaluateMultipleChoiceAnswer(question, submission);
      case SHORT_ANSWER -> evaluateShortAnswer(question, submission);
    };
  }

  private boolean evaluateMultipleChoiceAnswer(Question question, AnswerSubmission submission) {
    if (submission.getSelectedOptionId() == null) {
      return false;
    }

    // Find the correct option
    return question.getOptions().stream()
        .filter(opt -> !Boolean.TRUE.equals(opt.getDeleted()))
        .filter(opt -> Boolean.TRUE.equals(opt.getIsCorrect()))
        .anyMatch(opt -> opt.getId().equals(submission.getSelectedOptionId()));
  }

  private boolean evaluateShortAnswer(Question question, AnswerSubmission submission) {
    if (submission.getTextAnswer() == null || submission.getTextAnswer().isBlank()) {
      return false;
    }

    String correctAnswer = question.getCorrectAnswer();
    if (correctAnswer == null) {
      return false;
    }

    // Case-insensitive comparison with trimmed whitespace
    return submission.getTextAnswer().trim().equalsIgnoreCase(correctAnswer.trim());
  }

  private Option findSelectedOption(Question question, String selectedOptionId) {
    if (selectedOptionId == null) {
      return null;
    }

    return question.getOptions().stream()
        .filter(opt -> opt.getId().equals(selectedOptionId))
        .findFirst()
        .orElse(null);
  }

  private String formatCompletionTime(Integer seconds) {
    if (seconds == null) {
      return null;
    }
    int minutes = seconds / 60;
    int secs = seconds % 60;
    return String.format("%d:%02d", minutes, secs);
  }

  /**
   * Check if an attempt has expired based on quiz duration.
   */
  private boolean isAttemptExpired(QuizAttempt attempt) {
    Quiz quiz = attempt.getQuiz();
    if (quiz.getDurationMinutes() == null || attempt.getStartedAt() == null) {
      return false;
    }
    long elapsedSeconds = ChronoUnit.SECONDS.between(attempt.getStartedAt(), LocalDateTime.now());
    long totalSeconds = quiz.getDurationMinutes() * 60L;
    return elapsedSeconds >= totalSeconds;
  }

  /**
   * Auto-submit an expired attempt with score=0 and isPassed=false.
   */
  private void autoSubmitExpiredAttempt(QuizAttempt attempt) {
    Quiz quiz = attempt.getQuiz();
    if (quiz.getScope() != null) allocationAccess.check(quiz.getScope(), "QUIZ", attempt.getStudentId(), true);
    attempt.setSubmittedAt(quiz.getDurationMinutes() != null
        ? attempt.getStartedAt().plusMinutes(quiz.getDurationMinutes())
        : LocalDateTime.now());
    attempt.setScore(BigDecimal.ZERO);
    attempt.setAutoSubmitted(true);
    attempt.setIsPassed(false);
    if (quiz.getScope() != null) attempt.setIsPassed(null);
    quizAttemptRepository.save(attempt);
  }
}
