package com.techmap.learning.service;

import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.dto.response.QuizAnalyticsResponse;
import com.techmap.learning.entity.AttemptAnswer;
import com.techmap.learning.entity.Option;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.entity.QuizAttempt;
import com.techmap.learning.repository.QuizRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/**
 * Read-only quiz statistics for one scope (design D2–D6 of change add-quiz-score-analytics). D10: a student's score is
 * the latest submitted attempt; question wrong-rates count every submitted attempt; unsubmitted work is never a zero.
 */
@Service
@RequiredArgsConstructor
public class QuizAnalyticsService {
  static final String STUDENT_SCORE_RULE = "LATEST_SUBMITTED_ATTEMPT";
  static final String QUESTION_STATS_RULE = "ALL_SUBMITTED_ATTEMPTS";

  private final QuizRepository quizRepository;
  private final MongoTemplate mongoTemplate;
  private final ClassRoadmapAllocationService allocations;

  public QuizAnalyticsResponse analyze(String quizId, String allocationIdParam, String userId) {
    Quiz quiz = quizRepository.findByIdAndNotDeleted(quizId)
        .orElseThrow(() -> new com.techmap.learning.exception.AppException(
            com.techmap.learning.exception.ErrorCode.QUIZ_NOT_FOUND));
    String allocationId = allocationIdParam == null || allocationIdParam.isBlank() ? null : allocationIdParam.trim();
    boolean owner = Objects.equals(quiz.getTeacherId(), userId);

    ClassRoadmapAllocation allocation = null;
    if (allocationId != null) {
      allocation = allocations.requireTeacherAllocation(allocationId, userId);
      if (quiz.getRoadmapId() != null && !Objects.equals(quiz.getRoadmapId(), allocation.getRoadmapId())) {
        throw new com.techmap.shared.exception.AppException(
            com.techmap.shared.exception.ErrorCode.CANNOT_ACCESS_RESOURCE);
      }
    } else if (!owner) {
      throw new com.techmap.shared.exception.AppException(com.techmap.shared.exception.ErrorCode.FORBIDDEN);
    }

    List<QuizAttempt> submitted = submittedAttempts(quizId);
    final String scopeAllocationId = allocationId;
    List<QuizAttempt> inScope = submitted.stream()
        .filter(a -> Objects.equals(blankToNull(a.getAllocationId()), scopeAllocationId))
        .toList();

    List<QuizAnalyticsResponse.StudentScore> students = latestScorePerStudent(inScope);
    BigDecimal average = students.isEmpty() ? null : students.stream()
        .map(QuizAnalyticsResponse.StudentScore::getScore)
        .filter(Objects::nonNull)
        .reduce(BigDecimal.ZERO, BigDecimal::add)
        .divide(BigDecimal.valueOf(students.size()), 2, RoundingMode.HALF_UP);

    return QuizAnalyticsResponse.builder()
        .quizId(quiz.getId())
        .quizTitle(quiz.getTitle())
        .scope(QuizAnalyticsResponse.Scope.builder().allocationId(allocationId)
            .classId(allocation == null ? null : allocation.getClassId()).build())
        .rule(QuizAnalyticsResponse.Rule.builder().studentScore(STUDENT_SCORE_RULE)
            .questionStats(QUESTION_STATS_RULE).build())
        .studentCount(students.size())
        .submittedAttemptCount(inScope.size())
        .averageScore(average)
        .students(students)
        .questions(questionStats(inScope))
        .availableScopes(availableScopes(owner, userId, allocationId, allocation, submitted, inScope.size()))
        .build();
  }

  /** Every submitted attempt of the quiz; scope filtering happens in memory and only the chosen scope is returned. */
  private List<QuizAttempt> submittedAttempts(String quizId) {
    Query query = Query.query(Criteria.where("quiz_id").is(quizId)
        .and("deleted").ne(true)
        .and("submitted_at").ne(null));
    List<QuizAttempt> attempts = mongoTemplate.find(query, QuizAttempt.class);
    return attempts == null ? List.of() : attempts.stream().filter(a -> a.getSubmittedAt() != null).toList();
  }

  private static List<QuizAnalyticsResponse.StudentScore> latestScorePerStudent(List<QuizAttempt> attempts) {
    Map<String, QuizAttempt> latest = new LinkedHashMap<>();
    for (QuizAttempt attempt : attempts) {
      if (attempt.getStudentId() == null) continue;
      latest.merge(attempt.getStudentId(), attempt, (a, b) -> isLater(b, a) ? b : a);
    }
    return latest.values().stream()
        .map(a -> QuizAnalyticsResponse.StudentScore.builder().studentId(a.getStudentId())
            .studentName(a.getStudentName()).score(a.getScore()).attemptNumber(a.getAttemptNumber())
            .submittedAt(a.getSubmittedAt()).build())
        .sorted(Comparator.comparing(QuizAnalyticsResponse.StudentScore::getScore,
                Comparator.nullsLast(Comparator.<BigDecimal>reverseOrder()))
            .thenComparing(QuizAnalyticsResponse.StudentScore::getStudentName, Comparator.nullsLast(String::compareTo)))
        .toList();
  }

  /** True when {@code candidate} was submitted after {@code current}; ties fall back to the attempt number. */
  private static boolean isLater(QuizAttempt candidate, QuizAttempt current) {
    int byTime = candidate.getSubmittedAt().compareTo(current.getSubmittedAt());
    if (byTime != 0) return byTime > 0;
    return Objects.requireNonNullElse(candidate.getAttemptNumber(), 0) > Objects.requireNonNullElse(current.getAttemptNumber(), 0);
  }

  private static List<QuizAnalyticsResponse.QuestionStat> questionStats(List<QuizAttempt> attempts) {
    class Counter {
      String questionId;
      String text;
      String type;
      int attempts;
      int wrong;
    }
    Map<String, Counter> byKey = new LinkedHashMap<>();
    Map<String, List<String>> keysByQuestionId = new LinkedHashMap<>();
    List<QuizAttempt> oldestFirst = attempts.stream()
        .sorted(Comparator.comparing(QuizAttempt::getSubmittedAt)).toList();
    for (QuizAttempt attempt : oldestFirst) {
      Quiz snapshot = attempt.getQuiz();
      if (snapshot == null || snapshot.getQuestions() == null) continue;
      for (Question question : snapshot.getQuestions()) {
        if (question == null || Boolean.TRUE.equals(question.getDeleted()) || question.getId() == null) continue;
        String key = question.getId() + "#" + Integer.toHexString(signature(question).hashCode());
        Counter counter = byKey.computeIfAbsent(key, k -> {
          Counter created = new Counter();
          created.questionId = question.getId();
          created.text = question.getQuestionText();
          created.type = question.getQuestionType() == null ? null : question.getQuestionType().name();
          keysByQuestionId.computeIfAbsent(question.getId(), id -> new ArrayList<>()).add(k);
          return created;
        });
        counter.attempts++;
        if (!answeredCorrectly(attempt, question.getId())) counter.wrong++;
      }
    }
    return byKey.entrySet().stream().map(entry -> {
      Counter c = entry.getValue();
      int variant = keysByQuestionId.get(c.questionId).indexOf(entry.getKey()) + 1;
      Double rate = c.attempts == 0 ? null : Math.round((double) c.wrong / c.attempts * 10000) / 10000.0;
      return QuizAnalyticsResponse.QuestionStat.builder().questionId(c.questionId).variant(variant)
          .questionText(c.text).questionType(c.type).attempts(c.attempts).wrong(c.wrong).wrongRate(rate).build();
    }).sorted(Comparator.comparing(QuizAnalyticsResponse.QuestionStat::getWrongRate,
            Comparator.nullsLast(Comparator.<Double>reverseOrder()))
        .thenComparing(QuizAnalyticsResponse.QuestionStat::getAttempts, Comparator.reverseOrder())).toList();
  }

  /** A blank or missing answer is not correct; only the first answer stored for a question is considered. */
  private static boolean answeredCorrectly(QuizAttempt attempt, String questionId) {
    if (attempt.getAnswers() == null) return false;
    for (AttemptAnswer answer : attempt.getAnswers()) {
      if (answer != null && answer.getQuestion() != null && questionId.equals(answer.getQuestion().getId())) {
        return Boolean.TRUE.equals(answer.getIsCorrect());
      }
    }
    return false;
  }

  /** Identifies the content a student actually saw: text, type and the correct answer(s). */
  private static String signature(Question question) {
    String correct;
    if (question.getOptions() != null && !question.getOptions().isEmpty()) {
      correct = question.getOptions().stream()
          .filter(o -> !Boolean.TRUE.equals(o.getDeleted()) && Boolean.TRUE.equals(o.getIsCorrect()))
          .map(Option::getOptionText).filter(Objects::nonNull).sorted().collect(Collectors.joining("|"));
    } else {
      correct = question.getCorrectAnswer() == null ? "" : question.getCorrectAnswer().trim();
    }
    return Objects.toString(question.getQuestionText(), "") + "\u0001" + question.getQuestionType() + "\u0001" + correct;
  }

  private List<QuizAnalyticsResponse.AvailableScope> availableScopes(boolean owner, String userId, String currentAllocationId,
      ClassRoadmapAllocation currentAllocation, List<QuizAttempt> submitted, int currentCount) {
    List<QuizAnalyticsResponse.AvailableScope> scopes = new ArrayList<>();
    if (!owner) {
      // A teacher who only manages the class sees just the scope they asked for.
      scopes.add(QuizAnalyticsResponse.AvailableScope.builder().allocationId(currentAllocationId)
          .classId(currentAllocation == null ? null : currentAllocation.getClassId()).submittedAttempts(currentCount).build());
      return scopes;
    }
    Map<String, Integer> counts = new LinkedHashMap<>();
    for (QuizAttempt attempt : submitted) {
      counts.merge(Objects.toString(blankToNull(attempt.getAllocationId()), ""), 1, Integer::sum);
    }
    counts.putIfAbsent(Objects.toString(currentAllocationId, ""), 0);
    counts.forEach((key, count) -> {
      String id = key.isEmpty() ? null : key;
      if (id == null && count == 0) return; // no self-study attempts: nothing to offer
      // Another teacher's class is not listed, not even its attempt count, to the quiz owner.
      if (id != null && !id.equals(currentAllocationId) && !managesAllocation(id, userId)) return;
      ClassRoadmapAllocation known = id == null ? null : mongoTemplate.findById(id, ClassRoadmapAllocation.class);
      scopes.add(QuizAnalyticsResponse.AvailableScope.builder().allocationId(id)
          .classId(known == null ? null : known.getClassId()).submittedAttempts(count).build());
    });
    return scopes;
  }

  private boolean managesAllocation(String allocationId, String userId) {
    try {
      allocations.requireTeacherAllocation(allocationId, userId);
      return true;
    } catch (com.techmap.shared.exception.AppException denied) {
      return false;
    }
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }
}
