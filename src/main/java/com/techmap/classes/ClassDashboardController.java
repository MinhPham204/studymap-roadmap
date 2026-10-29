package com.techmap.classes;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/classes/{classId}/dashboard")
@PreAuthorize("hasAnyRole('TEACHER', 'STUDENT')")
@RequiredArgsConstructor
public class ClassDashboardController {
    private final ClassDashboardService service;
    @GetMapping
    public ApiResponse<?> report(@PathVariable String classId) { return ApiResponse.builder().result(service.report(classId, user())).build(); }
    @GetMapping("/compare")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<?> compare(@PathVariable String classId, @RequestParam String otherClassId) {
        return ApiResponse.builder().result(service.compare(classId, otherClassId, user())).build();
    }
    @GetMapping("/export")
    @PreAuthorize("hasRole('TEACHER')")
    public ResponseEntity<byte[]> export(@PathVariable String classId) {
        var csv = service.csv(classId, user());
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("class-report-" + classId + ".csv").build().toString())
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
    private String user() { return AuthenticationUtil.getUserIdFromToken(); }
}
