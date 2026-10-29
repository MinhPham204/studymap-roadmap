package com.techmap.classes;

import com.techmap.learning.entity.QuizAttempt;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;

@Service
public class ClassDashboardService {
    private final MongoTemplate mongo;
    private final ClassService classes;
    private final ClassAllocationService allocations;
    private final StudyProgressService progress;
    private final Clock clock;
    @Autowired
    public ClassDashboardService(MongoTemplate mongo, ClassService classes, ClassAllocationService allocations, StudyProgressService progress) {
        this(mongo, classes, allocations, progress, Clock.systemUTC());
    }
    ClassDashboardService(MongoTemplate mongo, ClassService classes, ClassAllocationService allocations, StudyProgressService progress, Clock clock) {
        this.mongo = mongo; this.classes = classes; this.allocations = allocations; this.progress = progress; this.clock = clock;
    }
    public record Source(String allocationId, String roadmapId, String versionId, String groupId) {}
    public record StudentReport(String studentId, String displayName, Instant joinedAt, int totalNodes, int completedNodes,
                                double progressPercent, Double averageQuizScore, long activeMillis, Instant lastActiveAt,
                                boolean inactive, List<StudyProgressService.Progress> allocations) {}
    public record QuestionStatistic(String allocationId, String versionId, String questionId, String questionText, int answeredCount, int incorrectCount) {}
    public record AssessmentStatistic(String allocationId, String versionId, String activityKey, String title, String kind,
                                      int submittedStudents, int scoredStudents, int pendingStudents, Double averageScore) {}
    public record ClassReport(String classId, String className, String scope, String window, Instant generatedAt, int rosterSize,
                              int progressDenominator, int quizContributors, double averageProgress, Double averageQuizScore,
                              List<Source> sources, List<StudentReport> students, List<AssessmentStatistic> assessments, List<QuestionStatistic> questions) {}
    public record Comparison(ClassReport left, ClassReport right) {}

    public ClassReport report(String classId, String viewerId) {
        var c = classes.detail(classId, viewerId);
        var roster = c.owner() ? c.students() : c.students().stream().filter(s -> s.userId().equals(viewerId)).toList();
        var assigned = mongo.find(Query.query(Criteria.where("classId").is(classId)), ClassAllocation.class);
        var sources = new LinkedHashMap<String, Source>(); var rows = new ArrayList<StudentReport>();
        for (var student : roster) {
            var scoped = new ArrayList<StudyProgressService.Progress>();
            for (var a : assigned) {
                try { allocations.access(classId, a.getId(), student.userId(), !c.owner()); }
                catch (AppException denied) { if (denied.getErrorCode() == ErrorCode.FORBIDDEN || denied.getErrorCode() == ErrorCode.ALLOCATION_NOT_STARTED) continue; throw denied; }
                sources.put(a.getId(), new Source(a.getId(), a.getRoadmapId(), a.getVersionId(), a.getGroupId()));
                scoped.add(progress.calculate(a, a.getVersionId(), student.userId()));
            }
            int total = scoped.stream().mapToInt(StudyProgressService.Progress::totalNodes).sum();
            int completed = scoped.stream().mapToInt(StudyProgressService.Progress::completedNodes).sum();
            var scores = scoped.stream().flatMap(p -> p.activities().stream()).filter(s -> s.activity().kind().equals("QUIZ"))
                    .map(StudyProgressService.ActivityState::score).filter(Objects::nonNull).toList();
            Double score = scores.isEmpty() ? null : scores.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            Instant lastActive = lastActivity(classId, student.userId());
            Instant activityBase = lastActive == null || lastActive.isBefore(student.joinedAt()) ? student.joinedAt() : lastActive;
            rows.add(new StudentReport(student.userId(), student.displayName(), student.joinedAt(), total, completed,
                    total == 0 ? 0 : completed * 100.0 / total, score, scoped.stream().mapToLong(StudyProgressService.Progress::activeMillis).sum(),
                    lastActive, !clock.instant().isBefore(activityBase.plus(Duration.ofDays(7))), scoped));
        }
        if (c.owner()) assigned.forEach(a -> sources.putIfAbsent(a.getId(), new Source(a.getId(), a.getRoadmapId(), a.getVersionId(), a.getGroupId())));
        var scored = rows.stream().map(StudentReport::averageQuizScore).filter(Objects::nonNull).toList();
        return new ClassReport(classId, c.name(), c.owner() ? "CLASS" : "SELF", "ALL_TIME", clock.instant(), roster.size(), roster.size(), scored.size(),
                rows.stream().mapToDouble(StudentReport::progressPercent).average().orElse(0),
                scored.isEmpty() ? null : scored.stream().mapToDouble(Double::doubleValue).average().orElse(0),
                List.copyOf(sources.values()), rows, assessments(rows), c.owner() ? questions(assigned, roster) : List.of());
    }

    public Comparison compare(String left, String right, String userId) {
        owner(left, userId); owner(right, userId); return new Comparison(report(left, userId), report(right, userId));
    }

    public String csv(String classId, String userId) {
        owner(classId, userId); var r = report(classId, userId); var lines = new ArrayList<String>();
        lines.add(csvRow(List.of("recordType", "classId", "className", "window", "generatedAt", "rosterSize", "progressDenominator", "quizContributors", "averageProgress", "averageQuizScore", "studentId", "studentName", "totalNodes", "completedNodes", "progressPercent", "activeMillis", "lastActiveAt", "inactive", "allocationId", "versionId", "nodeId", "nodeStatus", "nodeActiveMillis", "activityScores", "missingActivities", "questionId", "questionText", "answeredCount", "incorrectCount", "assessmentKey", "assessmentTitle", "assessmentKind", "submittedStudents", "scoredStudents", "pendingStudents", "averageAssessmentScore")));
        for (var s : r.students()) {
            boolean hasNode = false;
            for (var a : s.allocations()) for (var n : a.nodes()) {
                var cells = baseCells(r, s); cells.set(0, "NODE");
                cells.set(18, a.allocationId()); cells.set(19, a.versionId()); cells.set(20, n.nodeId()); cells.set(21, n.status()); cells.set(22, n.activeMillis());
                cells.set(23, n.activities().stream().filter(x -> x.score() != null).map(x -> x.activity().key() + "=" + x.score()).collect(java.util.stream.Collectors.joining(";")));
                cells.set(24, String.join(";", n.missing())); lines.add(csvRow(cells)); hasNode = true;
            }
            if (!hasNode) lines.add(csvRow(baseCells(r, s)));
        }
        for (var q : r.questions()) {
            var cells = new ArrayList<Object>(Collections.nCopies(36, "")); cells.set(0, "QUESTION"); cells.set(1, r.classId()); cells.set(2, r.className());
            cells.set(3, r.window()); cells.set(4, r.generatedAt()); cells.set(18, q.allocationId()); cells.set(19, q.versionId());
            cells.set(25, q.questionId()); cells.set(26, q.questionText()); cells.set(27, q.answeredCount()); cells.set(28, q.incorrectCount()); lines.add(csvRow(cells));
        }
        for (var stat : r.assessments()) {
            var cells = new ArrayList<Object>(Collections.nCopies(36, "")); cells.set(0, "ASSESSMENT"); cells.set(1, r.classId()); cells.set(2, r.className());
            cells.set(3, r.window()); cells.set(4, r.generatedAt()); cells.set(18, stat.allocationId()); cells.set(19, stat.versionId());
            cells.set(29, stat.activityKey()); cells.set(30, stat.title()); cells.set(31, stat.kind()); cells.set(32, stat.submittedStudents());
            cells.set(33, stat.scoredStudents()); cells.set(34, stat.pendingStudents()); cells.set(35, stat.averageScore()); lines.add(csvRow(cells));
        }
        return "\uFEFF" + String.join("\r\n", lines) + "\r\n";
    }

    public Instant lastActivity(String classId, String userId) {
        var times = new ArrayList<Instant>();
        addLatest(times, "ScopedStudyEvent", "scope.classId", "userId", classId, userId, "$receivedAt");
        addLatest(times, "QuizAttempt", "quiz.scope.classId", "student_id", classId, userId,
                new Document("$max", List.of("$started_at", new Document("$cond", Arrays.asList(new Document("$eq", List.of("$autoSubmitted", true)), null, "$submitted_at")))));
        addLatest(times, "AssignmentSubmission", "scope.classId", "student_id", classId, userId, "$submitted_at");
        addLatest(times, "FlashcardStudySession", "scope.classId", "student_id", classId, userId,
                new Document("$max", List.of("$started_at", "$completed_at", new Document("$max", "$progress.lastReviewedAt"))));
        return times.stream().max(Instant::compareTo).orElse(null);
    }

    private void addLatest(List<Instant> values, String collection, String scopeField, String userField, String classId, String userId, Object expression) {
        var found = mongo.getCollection(collection).aggregate(List.of(
                new Document("$match", new Document(scopeField, classId).append(userField, userId).append("deleted", new Document("$ne", true)).append("is_deleted", new Document("$ne", true))),
                new Document("$project", new Document("last", expression)), new Document("$sort", new Document("last", -1)), new Document("$limit", 1))).first();
        if (found != null && found.get("last") instanceof Date date) values.add(date.toInstant());
    }

    private List<QuestionStatistic> questions(List<ClassAllocation> assigned, List<Classroom.Student> roster) {
        if (roster.isEmpty()) return List.of();
        var result = new ArrayList<QuestionStatistic>();
        var studentIds = roster.stream().map(Classroom.Student::userId).toList();
        for (var a : assigned) {
            var attempts = mongo.find(Query.query(Criteria.where("quiz.scope.allocationId").is(a.getId()).and("quiz.scope.versionId").is(a.getVersionId())
                    .and("student_id").in(studentIds).and("submitted_at").ne(null).and("deleted").ne(true)), QuizAttempt.class);
            var grouped = new LinkedHashMap<String, List<com.techmap.learning.entity.AttemptAnswer>>();
            for (var attempt : attempts) for (var answer : attempt.getAnswers()) if (answer.getQuestion() != null && answer.getIsCorrect() != null)
                grouped.computeIfAbsent(answer.getQuestion().getId(), ignored -> new ArrayList<>()).add(answer);
            grouped.forEach((id, answers) -> result.add(new QuestionStatistic(a.getId(), a.getVersionId(), id, answers.getFirst().getQuestion().getQuestionText(), answers.size(),
                    (int) answers.stream().filter(answer -> Boolean.FALSE.equals(answer.getIsCorrect())).count())));
        }
        return result;
    }

    private List<Object> baseCells(ClassReport r, StudentReport s) {
        var cells = new ArrayList<Object>(Collections.nCopies(36, "")); cells.set(0, "STUDENT"); cells.set(1, r.classId()); cells.set(2, r.className()); cells.set(3, r.window()); cells.set(4, r.generatedAt());
        cells.set(5, r.rosterSize()); cells.set(6, r.progressDenominator()); cells.set(7, r.quizContributors()); cells.set(8, r.averageProgress()); cells.set(9, r.averageQuizScore());
        cells.set(10, s.studentId()); cells.set(11, s.displayName()); cells.set(12, s.totalNodes()); cells.set(13, s.completedNodes()); cells.set(14, s.progressPercent());
        cells.set(15, s.activeMillis()); cells.set(16, s.lastActiveAt()); cells.set(17, s.inactive()); return cells;
    }
    private List<AssessmentStatistic> assessments(List<StudentReport> rows) {
        var grouped = new LinkedHashMap<String, List<StudyProgressService.ActivityState>>();
        var contexts = new HashMap<String, StudyProgressService.Progress>();
        for (var row : rows) for (var p : row.allocations()) for (var state : p.activities()) {
            if (!state.activity().kind().equals("QUIZ") && !state.activity().kind().equals("ASSIGNMENT")) continue;
            String key = p.allocationId() + ":" + p.versionId() + ":" + state.activity().key();
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(state); contexts.put(key, p);
        }
        var result = new ArrayList<AssessmentStatistic>();
        grouped.forEach((key, states) -> {
            var p = contexts.get(key); var activity = states.getFirst().activity();
            var scores = states.stream().map(StudyProgressService.ActivityState::score).filter(Objects::nonNull).toList();
            int submitted = (int) states.stream().filter(s -> s.score() != null || s.satisfied() || s.pendingGrading() || s.rejected()).count();
            result.add(new AssessmentStatistic(p.allocationId(), p.versionId(), activity.key(), activity.title(), activity.kind(), submitted,
                    scores.size(), (int) states.stream().filter(StudyProgressService.ActivityState::pendingGrading).count(),
                    scores.isEmpty() ? null : scores.stream().mapToDouble(Double::doubleValue).average().orElse(0)));
        });
        return result;
    }
    private String csvRow(List<?> cells) { return cells.stream().map(ClassDashboardService::csvCell).collect(java.util.stream.Collectors.joining(",")); }
    static String csvCell(Object value) {
        String text = value == null ? "" : value.toString();
        if (!(value instanceof Number) && text.stripLeading().matches("(?s)^[=+@\\-\\t\\r].*")) text = "'" + text;
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }
    private void owner(String classId, String userId) { if (!classes.detail(classId, userId).owner()) throw new AppException(ErrorCode.FORBIDDEN); }
}
