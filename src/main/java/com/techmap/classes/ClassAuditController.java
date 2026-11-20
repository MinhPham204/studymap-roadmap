package com.techmap.classes;

import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

@RestController
@RequestMapping("/api/classes/{classId}/audit")
@RequiredArgsConstructor
public class ClassAuditController {
    private final ClassAuditService service;
    @GetMapping("/export")
    @PreAuthorize("hasRole('TEACHER')")
    public ResponseEntity<StreamingResponseBody> export(@PathVariable String classId,
            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to) {
        var result = service.export(classId, AuthenticationUtil.getUserIdFromToken(), from, to);
        return ResponseEntity.ok().header("Content-Type", "text/csv; charset=UTF-8")
                .header("Content-Disposition", "attachment; filename=class-audit-log.csv")
                .header("Cache-Control", "no-store")
                .header("Access-Control-Expose-Headers", "Content-Disposition, X-Audit-Coverage-From")
                .header("X-Audit-Coverage-From", result.coverageFrom() == null ? "not-recorded" : result.coverageFrom().toString())
                .body(output -> ClassAuditService.writeCsv(result, new OutputStreamWriter(output, StandardCharsets.UTF_8)));
    }
}
