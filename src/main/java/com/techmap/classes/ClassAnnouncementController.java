package com.techmap.classes;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static com.techmap.classes.ClassAnnouncementDtos.*;

@RestController
@RequestMapping("/api/classes/{classId}/announcements")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
public class ClassAnnouncementController {
    private final ClassAnnouncementService service;
    @GetMapping
    public ApiResponse<List<AnnouncementResponse>> list(@PathVariable String classId) {
        return success(service.list(classId, AuthenticationUtil.getUserIdFromToken()));
    }
    @GetMapping("/page")
    public ApiResponse<AnnouncementPage> page(@PathVariable String classId,
            @RequestParam(defaultValue = "ALL") String audience, @RequestParam(required = false) String groupId,
            @RequestParam(defaultValue = "20") int limit, @RequestParam(required = false) String cursor) {
        return success(service.page(classId, audience, groupId, limit, cursor, AuthenticationUtil.getUserIdFromToken()));
    }
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<AnnouncementResponse> create(@PathVariable String classId, @Valid @RequestBody CreateAnnouncementRequest request) {
        return success(service.create(classId, request, AuthenticationUtil.getUserIdFromToken()));
    }
    @PostMapping("/{announcementId}/retry")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<AnnouncementResponse> retry(@PathVariable String classId, @PathVariable String announcementId) {
        return success(service.retry(classId, announcementId, AuthenticationUtil.getUserIdFromToken()));
    }
    private <T> ApiResponse<T> success(T result) { return ApiResponse.<T>builder().result(result).build(); }
    @PutMapping("/{announcementId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<AnnouncementResponse> edit(@PathVariable String classId, @PathVariable String announcementId,
            @Valid @RequestBody EditAnnouncementRequest request) {
        return success(service.edit(classId, announcementId, request, AuthenticationUtil.getUserIdFromToken()));
    }
    @PatchMapping("/{announcementId}/pin")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<AnnouncementResponse> pin(@PathVariable String classId, @PathVariable String announcementId,
            @Valid @RequestBody PinAnnouncementRequest request) {
        return success(service.pin(classId, announcementId, request, AuthenticationUtil.getUserIdFromToken()));
    }
    @DeleteMapping("/{announcementId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Void> delete(@PathVariable String classId, @PathVariable String announcementId,
            @RequestParam String requestId, @RequestParam Long expectedRevision) {
        service.delete(classId, announcementId, requestId, expectedRevision, AuthenticationUtil.getUserIdFromToken());
        return success(null);
    }
}
