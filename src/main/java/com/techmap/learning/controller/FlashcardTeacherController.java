package com.techmap.learning.controller;

import com.techmap.learning.dto.ApiResponse;
import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.service.FlashcardService;
import com.techmap.roadmap.config.aop.annotation.CheckRoadmapAccess;
import com.techmap.shared.utils.AuthenticationUtil;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/v1/flashcard-sets", "/learning/api/v1/flashcard-sets"})
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@PreAuthorize("hasRole('TEACHER')")
public class FlashcardTeacherController {

  FlashcardService flashcardService;

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<FlashcardDtos.SetResponse> create(@Valid @RequestBody FlashcardDtos.CreateSetRequest request) {
    return response("Flashcard set created", flashcardService.createSet(request, userId()));
  }

  @GetMapping("/my-sets")
  public ApiResponse<List<FlashcardDtos.SetResponse>> mySets(@RequestParam(required = false) String roadmapId) {
    return response("Flashcard sets retrieved", flashcardService.getTeacherSets(userId(), roadmapId));
  }

  @GetMapping("/{setId}")
  public ApiResponse<FlashcardDtos.SetResponse> get(@PathVariable String setId) {
    return response("Flashcard set retrieved", flashcardService.getTeacherSet(setId, userId()));
  }

  @GetMapping("/{setId}/published")
  @CheckRoadmapAccess(roadmapIdParam = "roadmapId")
  public ApiResponse<FlashcardDtos.SetResponse> getPublishedForRoadmap(
      @PathVariable String setId, @RequestParam String roadmapId) {
    return response("Published flashcard set retrieved",
        flashcardService.getPublishedSetForRoadmap(setId, roadmapId));
  }

  @PostMapping("/{setId}/duplicate")
  public ApiResponse<FlashcardDtos.SetResponse> duplicate(@PathVariable String setId,
      @Valid @RequestBody FlashcardDtos.DuplicateSetRequest request) {
    return response("Flashcard set copied to a new draft asset", flashcardService.duplicateSet(setId, request, userId()));
  }

  @PutMapping("/{setId}")
  public ApiResponse<FlashcardDtos.SetResponse> update(
      @PathVariable String setId, @Valid @RequestBody FlashcardDtos.UpdateSetRequest request) {
    return response("Flashcard set updated", flashcardService.updateSet(setId, request, userId()));
  }

  @PutMapping("/{setId}/visibility")
  public ApiResponse<FlashcardDtos.SetResponse> visibility(
      @PathVariable String setId, @RequestBody Map<String, Boolean> request) {
    return response("Flashcard visibility updated",
        flashcardService.toggleVisibility(setId, Boolean.TRUE.equals(request.get("visible")), userId()));
  }

  @DeleteMapping("/{setId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable String setId) {
    flashcardService.deleteSet(setId, userId());
  }

  @PostMapping("/{setId}/cards")
  public ApiResponse<FlashcardDtos.SetResponse> addCard(
      @PathVariable String setId, @Valid @RequestBody FlashcardDtos.CardRequest request) {
    return response("Flashcard added", flashcardService.addCard(setId, request, userId()));
  }

  @PutMapping("/{setId}/cards/{cardId}")
  public ApiResponse<FlashcardDtos.SetResponse> updateCard(
      @PathVariable String setId, @PathVariable String cardId,
      @Valid @RequestBody FlashcardDtos.CardRequest request) {
    return response("Flashcard updated", flashcardService.updateCard(setId, cardId, request, userId()));
  }

  @DeleteMapping("/{setId}/cards/{cardId}")
  public ApiResponse<FlashcardDtos.SetResponse> deleteCard(
      @PathVariable String setId, @PathVariable String cardId) {
    return response("Flashcard deleted", flashcardService.deleteCard(setId, cardId, userId()));
  }

  @PutMapping("/{setId}/cards/reorder")
  public ApiResponse<FlashcardDtos.SetResponse> reorder(
      @PathVariable String setId, @Valid @RequestBody FlashcardDtos.ReorderRequest request) {
    return response("Flashcards reordered", flashcardService.reorderCards(setId, request, userId()));
  }

  @PostMapping(value = "/{setId}/import", consumes = "multipart/form-data")
  public ApiResponse<FlashcardDtos.ImportResponse> importCards(
      @PathVariable String setId, @RequestParam MultipartFile file,
      @RequestParam(defaultValue = "false") boolean replace) {
    return response("Flashcards imported", flashcardService.importCards(setId, file, replace, userId()));
  }

  @GetMapping("/{setId}/analytics")
  public ApiResponse<FlashcardDtos.AnalyticsResponse> analytics(@PathVariable String setId) {
    return response("Flashcard analytics retrieved", flashcardService.analytics(setId, userId()));
  }

  private String userId() { return AuthenticationUtil.getUserIdFromToken(); }

  private <T> ApiResponse<T> response(String message, T result) {
    return ApiResponse.<T>builder().message(message).result(result).build();
  }
}
