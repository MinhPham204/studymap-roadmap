package com.techmap.classes;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/classes/{classId}/learning-alerts")
@PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
@RequiredArgsConstructor
public class LearningAlertController {
    private final LearningAlertService alerts;
    @GetMapping
    public ApiResponse<?> list(@PathVariable String classId) {
        return ApiResponse.builder().result(alerts.list(classId, AuthenticationUtil.getUserIdFromToken())).build();
    }
}
