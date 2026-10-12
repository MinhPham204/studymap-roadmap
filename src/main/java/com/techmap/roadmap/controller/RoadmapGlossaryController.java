package com.techmap.roadmap.controller;

import com.techmap.roadmap.config.aop.annotation.CheckRoadmapAccess;
import com.techmap.roadmap.config.aop.annotation.RequireEditAccess;
import com.techmap.roadmap.dto.request.glossary.CreateGlossaryEntryRequest;
import com.techmap.roadmap.dto.request.glossary.UpdateGlossaryEntryRequest;
import com.techmap.roadmap.dto.response.glossary.GlossaryEntryResponse;
import com.techmap.roadmap.service.IRoadmapGlossaryService;
import com.techmap.shared.dto.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@RequestMapping("api/roadmap")
@Tag(name = "Roadmap glossary controller")
public class RoadmapGlossaryController {

  IRoadmapGlossaryService roadmapGlossaryService;

  @Operation(summary = "List glossary entries on roadmap")
  @GetMapping("/{roadmapId}/glossary")
  @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
  public ApiResponse<List<GlossaryEntryResponse>> getGlossaryEntries(@PathVariable String roadmapId) {
    return ApiResponse.<List<GlossaryEntryResponse>>builder()
        .result(roadmapGlossaryService.getGlossaryEntries(roadmapId))
        .build();
  }

  @Operation(summary = "Create glossary entry")
  @PostMapping("/{roadmapId}/glossary")
  @RequireEditAccess(roadmapIdParam = "roadmapId")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<GlossaryEntryResponse> createGlossaryEntry(
      @PathVariable String roadmapId,
      @Valid @RequestBody CreateGlossaryEntryRequest request) {
    return ApiResponse.<GlossaryEntryResponse>builder()
        .result(roadmapGlossaryService.createGlossaryEntry(roadmapId, request))
        .message("Glossary entry created successfully")
        .build();
  }

  @Operation(summary = "Update glossary entry")
  @PutMapping("/{roadmapId}/glossary/{entryId}")
  @RequireEditAccess(roadmapIdParam = "roadmapId")
  public ApiResponse<GlossaryEntryResponse> updateGlossaryEntry(
      @PathVariable String roadmapId,
      @PathVariable String entryId,
      @Valid @RequestBody UpdateGlossaryEntryRequest request) {
    return ApiResponse.<GlossaryEntryResponse>builder()
        .result(roadmapGlossaryService.updateGlossaryEntry(roadmapId, entryId, request))
        .message("Glossary entry updated successfully")
        .build();
  }

  @Operation(summary = "Delete glossary entry")
  @DeleteMapping("/{roadmapId}/glossary/{entryId}")
  @RequireEditAccess(roadmapIdParam = "roadmapId")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteGlossaryEntry(
      @PathVariable String roadmapId,
      @PathVariable String entryId) {
    roadmapGlossaryService.deleteGlossaryEntry(roadmapId, entryId);
  }
}
