package com.techmap.classes;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/classes/dashboard")
@RequiredArgsConstructor
public class ClassesDashboardController {
    private final ClassesDashboardService dashboard;
    private final ClassesProgressService progress;

    @GetMapping("/progress")
    @PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
    public ApiResponse<java.util.Map<String, ClassesProgressService.Progress>> progress() {
        return ApiResponse.<java.util.Map<String, ClassesProgressService.Progress>>builder()
                .result(progress.overview(AuthenticationUtil.getUserIdFromToken())).build();
    }
    @GetMapping("/recent-content")
    @PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
    public ApiResponse<java.util.List<ClassesDashboardService.RecentItem>> recentContent() {
        return ApiResponse.<java.util.List<ClassesDashboardService.RecentItem>>builder()
                .result(dashboard.recentContent(AuthenticationUtil.getUserIdFromToken())).build();
    }

    @GetMapping("/upcoming")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<ClassesDashboardService.Upcoming> upcoming() {
        return ApiResponse.<ClassesDashboardService.Upcoming>builder()
                .result(dashboard.upcoming(AuthenticationUtil.getUserIdFromToken())).build();
    }
}
