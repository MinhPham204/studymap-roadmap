package com.techmap.classes;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.dto.request.SubmitQuizRequest;
import com.techmap.learning.dto.request.assignment.SubmitAssignmentRequest;
import com.techmap.learning.dto.request.assignment.GradeSubmissionRequest;
import com.techmap.learning.entity.LearningScope;
import com.techmap.learning.service.impl.QuizAttemptServiceImpl;
import com.techmap.learning.service.impl.AssignmentSubmissionServiceImpl;
import com.techmap.learning.service.FlashcardService;
import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/classes/{classId}/legacy-allocations/{allocationId}/learning/{versionId}")
@PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
@RequiredArgsConstructor
public class AllocationLearningController {
    private final QuizAttemptServiceImpl quizzes;
    private final FlashcardService flashcards;
    private final AssignmentSubmissionServiceImpl assignments;
    private final AllocationLearningAccess access;
    private final org.springframework.data.mongodb.core.MongoTemplate mongo;

    @PostMapping("/quizzes/{contentId}/start")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<?> startQuiz(@PathVariable String classId, @PathVariable String allocationId,
                                    @PathVariable String versionId, @PathVariable String contentId) {
        return ok(quizzes.startScopedAttempt(scope(classId, allocationId, versionId, contentId), userId(), AuthenticationUtil.getUserNameFromToken()));
    }

    @GetMapping("/quizzes/{contentId}/attempts")
    public ApiResponse<?> quizAttempts(@PathVariable String classId, @PathVariable String allocationId,
                                       @PathVariable String versionId, @PathVariable String contentId) {
        var s = scope(classId, allocationId, versionId, contentId);
        access.check(s, "QUIZ", userId(), false);
        return ok(quizzes.getStudentAttemptsForQuiz(s.instanceId(), userId()));
    }

    @GetMapping("/quizzes/{contentId}/class-attempts")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<?> classAttempts(@PathVariable String classId, @PathVariable String allocationId,
                                      @PathVariable String versionId, @PathVariable String contentId) {
        return ok(quizzes.getScopedClassAttempts(scope(classId, allocationId, versionId, contentId), userId()));
    }

    @GetMapping("/quizzes/{contentId}/attempts/{attemptId}")
    public ApiResponse<?> quizResult(@PathVariable String classId, @PathVariable String allocationId,
                                     @PathVariable String versionId, @PathVariable String contentId, @PathVariable String attemptId) {
        var s = scope(classId, allocationId, versionId, contentId); requireAttempt(s, attemptId, false);
        return ok(quizzes.getAttemptById(attemptId, userId(), true));
    }

    @PostMapping("/quizzes/{contentId}/attempts/{attemptId}/submit")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<?> submitQuiz(@PathVariable String classId, @PathVariable String allocationId,
                                     @PathVariable String versionId, @PathVariable String contentId, @PathVariable String attemptId,
                                     @Valid @RequestBody SubmitQuizRequest request) {
        var s = scope(classId, allocationId, versionId, contentId); requireAttempt(s, attemptId, true);
        return ok(quizzes.submitAttempt(attemptId, request, userId()));
    }

    @PostMapping("/flashcards/{contentId}/start")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<?> startFlashcards(@PathVariable String classId, @PathVariable String allocationId,
                                          @PathVariable String versionId, @PathVariable String contentId) {
        return ok(flashcards.startScopedSession(scope(classId, allocationId, versionId, contentId), userId()));
    }

    @PutMapping("/flashcards/{contentId}/sessions/{sessionId}/cards/{cardId}")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<?> rate(@PathVariable String classId, @PathVariable String allocationId,
                              @PathVariable String versionId, @PathVariable String contentId,
                              @PathVariable String sessionId, @PathVariable String cardId,
                              @Valid @RequestBody FlashcardDtos.RateCardRequest request) {
        requireSession(scope(classId, allocationId, versionId, contentId), sessionId);
        return ok(flashcards.rateCard(sessionId, cardId, request, userId()));
    }

    @PostMapping("/flashcards/{contentId}/sessions/{sessionId}/complete")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<?> complete(@PathVariable String classId, @PathVariable String allocationId,
                                  @PathVariable String versionId, @PathVariable String contentId, @PathVariable String sessionId) {
        requireSession(scope(classId, allocationId, versionId, contentId), sessionId);
        return ok(flashcards.completeSession(sessionId, userId()));
    }

    @GetMapping("/assignments/{contentId}")
    public ApiResponse<?> assignment(@PathVariable String classId, @PathVariable String allocationId,
                                     @PathVariable String versionId, @PathVariable String contentId) {
        return ok(access.assignment(scope(classId, allocationId, versionId, contentId), userId(), false));
    }

    @PostMapping("/assignments/{contentId}/submit")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<?> submitAssignment(@PathVariable String classId, @PathVariable String allocationId,
                                           @PathVariable String versionId, @PathVariable String contentId,
                                           @Valid @RequestBody SubmitAssignmentRequest request) {
        return ok(assignments.submitScoped(scope(classId, allocationId, versionId, contentId), request));
    }

    @GetMapping("/assignments/{contentId}/submission")
    public ApiResponse<?> mySubmission(@PathVariable String classId, @PathVariable String allocationId,
                                      @PathVariable String versionId, @PathVariable String contentId) {
        return ok(assignments.getScoped(scope(classId, allocationId, versionId, contentId)));
    }

    @GetMapping("/assignments/{contentId}/submissions")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<?> submissions(@PathVariable String classId, @PathVariable String allocationId,
                                      @PathVariable String versionId, @PathVariable String contentId) {
        return ok(assignments.scopedSubmissions(scope(classId, allocationId, versionId, contentId)));
    }

    @PutMapping("/assignments/{contentId}/submissions/{submissionId}/grade")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<?> grade(@PathVariable String classId, @PathVariable String allocationId,
                               @PathVariable String versionId, @PathVariable String contentId, @PathVariable String submissionId,
                               @Valid @RequestBody GradeSubmissionRequest request) {
        return ok(assignments.gradeScoped(scope(classId, allocationId, versionId, contentId), submissionId, request));
    }

    public record RejectRequest(String feedback) {}
    @PostMapping("/assignments/{contentId}/submissions/{submissionId}/reject")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<?> reject(@PathVariable String classId, @PathVariable String allocationId,
                                @PathVariable String versionId, @PathVariable String contentId, @PathVariable String submissionId,
                                @RequestBody RejectRequest request) {
        return ok(assignments.rejectScoped(scope(classId, allocationId, versionId, contentId), submissionId, request.feedback()));
    }

    private void requireAttempt(LearningScope s, String id, boolean write) {
        access.check(s, "QUIZ", userId(), write);
        var a = mongo.findById(id, com.techmap.learning.entity.QuizAttempt.class);
        if (a == null || !s.equals(a.getQuiz().getScope())) denied();
    }
    private void requireSession(LearningScope s, String id) {
        access.check(s, "FLASHCARD", userId(), true);
        var session = mongo.findById(id, com.techmap.learning.entity.FlashcardStudySession.class);
        if (session == null || !s.equals(session.getScope())) denied();
    }
    private void denied() { throw new com.techmap.shared.exception.AppException(com.techmap.shared.exception.ErrorCode.FORBIDDEN); }
    private LearningScope scope(String c, String a, String v, String content) { return new LearningScope(c, a, v, content); }
    private String userId() { return AuthenticationUtil.getUserIdFromToken(); }
    private ApiResponse<?> ok(Object value) { return ApiResponse.builder().result(value).build(); }
}
