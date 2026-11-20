package com.techmap.classes;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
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
