package com.techmap.classes;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.techmap.classes.ClassDtos.*;

@RestController
@RequestMapping("/api/classes")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
public class ClassController {
    private final ClassService service;
    private final ClassesDashboardService dashboard;
    private final ObjectProvider<ClassLearningProgressService> learningProgress;
    private final StudentClassLeaderboardService studentLeaderboard;

    @GetMapping
    public ApiResponse<List<ClassResponse>> list() {
        return success(service.list(userId()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassResponse> create(@Valid @RequestBody SaveRequest request) {
        return success(service.create(request, userId()));
    }

    @GetMapping("/{classId}")
    public ApiResponse<ClassResponse> detail(@PathVariable String classId) {
        return success(service.detail(classId, userId()));
    }

    @GetMapping("/{classId}/submissions")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<ClassesDashboardService.ClassSubmissionRow>> submissions(@PathVariable String classId) {
        return success(dashboard.submissions(classId, userId()));
    }

    @GetMapping("/{classId}/students/{studentId}/learning")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassesDashboardService.StudentLearningDetail> studentLearning(
            @PathVariable String classId, @PathVariable String studentId,
            @RequestParam(required = false) String allocationId) {
        return success(dashboard.studentDetail(classId, studentId, userId(), allocationId));
    }

    @GetMapping("/{classId}/leaderboard")
    @PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
    public ApiResponse<List<ClassesDashboardService.LeaderboardEntry>> leaderboard(@PathVariable String classId) {
        return success(dashboard.leaderboard(classId, userId()));
    }

    @GetMapping("/{classId}/dashboard")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassesDashboardService.ClassDashboard> classDashboard(@PathVariable String classId) {
        return success(dashboard.dashboard(classId, userId()));
    }

    @GetMapping("/{classId}/learning-progress")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassLearningProgressDtos.LearningProgressResponse> learningProgress(
            @PathVariable String classId,
            @RequestParam(required = false) String allocationId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false, defaultValue = "ALL") String learningStatus,
            @RequestParam(required = false) Boolean overdue,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return success(learningProgress.getObject().get(classId, allocationId, q, learningStatus, overdue, page, size, userId()));
    }

    @PutMapping("/{classId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassResponse> edit(@PathVariable String classId, @Valid @RequestBody SaveRequest request) {
        return success(service.edit(classId, request, userId()));
    }

    @PostMapping("/invitations/preview")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<InvitationResponse> preview(@Valid @RequestBody JoinRequest request) {
        return success(service.preview(request.code(), userId()));
    }

    @PostMapping("/{classId}/invitations/rotate")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassResponse> rotate(@PathVariable String classId, @RequestBody RevisionRequest request) {
        return success(service.rotateInvitation(classId, request, userId()));
    }
    @PatchMapping("/{classId}/enrollment")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassResponse> enrollment(@PathVariable String classId, @RequestBody EnrollmentRequest request) {
        return success(service.enrollment(classId, request, userId()));
    }

    @PatchMapping("/{classId}/student-leaderboard")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ClassResponse> studentLeaderboard(@PathVariable String classId,
            @RequestBody StudentLeaderboardRequest request) {
        return success(service.studentLeaderboard(classId, request, userId()));
    }

    @GetMapping("/{classId}/student-leaderboard")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<StudentClassLeaderboardService.Result> studentLeaderboard(@PathVariable String classId,
            @RequestParam(defaultValue = "PROGRESS") StudentClassLeaderboardService.Mode mode) {
        return success(studentLeaderboard.get(classId, userId(), mode));
    }

    @PostMapping("/join")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<ClassResponse> join(@Valid @RequestBody JoinRequest request) {
        return success(service.join(request.code(), userId(), AuthenticationUtil.getUserNameFromToken()));
    }

    @DeleteMapping("/{classId}/membership")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Void> leave(@PathVariable String classId) {
        service.leave(classId, userId());
        return success(null);
    }

    @DeleteMapping("/{classId}/students/{studentId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Void> remove(@PathVariable String classId, @PathVariable String studentId) {
        service.remove(classId, studentId, userId());
        return success(null);
    }

    private String userId() { return AuthenticationUtil.getUserIdFromToken(); }

    private <T> ApiResponse<T> success(T result) {
        return ApiResponse.<T>builder().result(result).build();
    }
}
