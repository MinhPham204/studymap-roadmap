package com.techmap.classes;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.techmap.classes.ClassGroupDtos.*;

@RestController
@RequestMapping("/api/classes/{classId}/groups")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
public class ClassGroupController {
    private final ClassGroupService service;

    @GetMapping
    public ApiResponse<List<GroupResponse>> list(@PathVariable String classId) {
        return success(service.list(classId, userId()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<GroupResponse> create(@PathVariable String classId, @Valid @RequestBody SaveGroupRequest request) {
        return success(service.create(classId, request, userId()));
    }

    @PutMapping("/{groupId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<GroupResponse> edit(@PathVariable String classId, @PathVariable String groupId,
                                          @Valid @RequestBody SaveGroupRequest request) {
        return success(service.edit(classId, groupId, request, userId()));
    }

    @DeleteMapping("/{groupId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Void> delete(@PathVariable String classId, @PathVariable String groupId) {
        service.delete(classId, groupId, userId());
        return success(null);
    }

    private String userId() { return AuthenticationUtil.getUserIdFromToken(); }
    private <T> ApiResponse<T> success(T result) { return ApiResponse.<T>builder().result(result).build(); }
}
