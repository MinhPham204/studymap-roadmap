package com.techmap.classes;

import com.techmap.shared.dto.ApiResponse;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static com.techmap.classes.AllocationDtos.*;

@RestController
@RequestMapping("/api/publications")
@RequiredArgsConstructor
@PreAuthorize("hasRole('TEACHER')")
public class PublishedVersionController {
    private final PublishedVersionService service;
    @GetMapping("/sources")
    public ApiResponse<List<Source>> sources() {
        return ApiResponse.<List<Source>>builder().result(service.sources(AuthenticationUtil.getUserIdFromToken())).build();
    }
    @GetMapping("/{roadmapId}/versions")
    public ApiResponse<List<VersionSummary>> versions(@PathVariable String roadmapId) {
        return ApiResponse.<List<VersionSummary>>builder().result(service.list(roadmapId, AuthenticationUtil.getUserIdFromToken())).build();
    }
    @PostMapping("/{roadmapId}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<VersionSummary> publish(@PathVariable String roadmapId, @RequestBody PublishRequest request) {
        return ApiResponse.<VersionSummary>builder().result(service.publish(roadmapId, request, AuthenticationUtil.getUserIdFromToken())).build();
    }
}
