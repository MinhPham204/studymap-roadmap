package com.techmap.learning.controller;

import org.springframework.web.bind.annotation.RequestParam;

import com.techmap.learning.dto.ApiResponse;
import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.service.FlashcardService;
import com.techmap.roadmap.config.aop.annotation.CheckRoadmapAccess;
import com.techmap.shared.utils.AuthenticationUtil;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping({"/api/v1/student/flashcards", "/learning/api/v1/student/flashcards"})
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@PreAuthorize("hasAnyRole('STUDENT', 'TEACHER')")
public class FlashcardStudentController {

  FlashcardService flashcardService;

  @GetMapping("/sets")
  public ApiResponse<List<FlashcardDtos.SetResponse>> availableSets() {
    return response("Available flashcard sets retrieved", flashcardService.getAvailableSets(userId()));
  }

  @GetMapping("/roadmaps/{roadmapId}/sets")
  @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
  public ApiResponse<List<FlashcardDtos.SetResponse>> publishedSetsForRoadmap(@PathVariable String roadmapId) {
    return response("Published flashcard sets retrieved",
        flashcardService.getPublishedSetsForRoadmap(roadmapId, userId()));
  }

  @PostMapping("/roadmaps/{roadmapId}/sets/{setId}/sessions")
  @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
  public ApiResponse<FlashcardDtos.SessionResponse> startPublished(
      @PathVariable String roadmapId, @PathVariable String setId) {
    return response("Published flashcard session started",
        flashcardService.startPublishedSession(setId, roadmapId, userId()));
  }

  @PostMapping("/sets/{setId}/sessions")
  public ApiResponse<FlashcardDtos.SessionResponse> start(@PathVariable String setId,
      @RequestParam(required = false) String allocationId, @RequestParam(required = false) String logicalActivityId) {
    return response("Flashcard session started", flashcardService.startSession(setId, userId(), allocationId, logicalActivityId));
  }

  @GetMapping("/sessions/{sessionId}")
  public ApiResponse<FlashcardDtos.SessionResponse> session(@PathVariable String sessionId) {
    return response("Flashcard session retrieved", flashcardService.getSession(sessionId, userId()));
  }

  @PutMapping("/sessions/{sessionId}/cards/{cardId}")
  public ApiResponse<FlashcardDtos.SessionResponse> rate(
      @PathVariable String sessionId, @PathVariable String cardId,
      @Valid @RequestBody FlashcardDtos.RateCardRequest request) {
    return response("Flashcard progress saved",
        flashcardService.rateCard(sessionId, cardId, request, userId()));
  }

  @PostMapping("/sessions/{sessionId}/complete")
  public ApiResponse<FlashcardDtos.SessionResponse> complete(@PathVariable String sessionId) {
    return response("Flashcard session completed", flashcardService.completeSession(sessionId, userId()));
  }

  private String userId() { return AuthenticationUtil.getUserIdFromToken(); }

  private <T> ApiResponse<T> response(String message, T result) {
    return ApiResponse.<T>builder().message(message).result(result).build();
  }
}
