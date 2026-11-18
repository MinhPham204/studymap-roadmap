package com.techmap.learning.service;

import com.techmap.learning.dto.flashcard.FlashcardDtos;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.entity.FlashcardStudySession;
import com.techmap.learning.exception.AppException;
import com.techmap.learning.exception.ErrorCode;
import com.techmap.learning.repository.FlashcardSetRepository;
import com.techmap.learning.repository.FlashcardStudySessionRepository;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.learning.service.RoadmapAssetMutationGuard;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.ClassActivityPlacementService;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.classes.Classroom;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Service;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class FlashcardService {

  static int MAX_IMPORT_ROWS = 500;

  FlashcardSetRepository setRepository;
  FlashcardStudySessionRepository sessionRepository;
  RoadMapRepository roadMapRepository;
  RoadmapAssetMutationGuard assetMutationGuard;
  AssetDuplicateRequestService duplicateRequests;
  MongoTemplate mongo;
  RoadmapVersionService roadmapVersions;
  ClassRoadmapAllocationService allocations;
  ClassActivityPlacementService placements;

  @Transactional
  public FlashcardDtos.SetResponse createSet(FlashcardDtos.CreateSetRequest request, String teacherId) {
    validateSchedule(request.getStartDate(), request.getEndDate());
    validateTeacherRoadmapAccess(request.getRoadmapId(), teacherId);
    FlashcardSet set = FlashcardSet.builder()
        .title(request.getTitle().trim())
        .description(trimToNull(request.getDescription()))
        .teacherId(teacherId)
        .libraryListed(false)
        .roadmapId(trimToNull(request.getRoadmapId()))
        .nodeId(trimToNull(request.getNodeId()))
        .visible(Boolean.TRUE.equals(request.getVisible()))
        .startDate(request.getStartDate())
        .endDate(request.getEndDate())
        .build();
    return toSetResponse(setRepository.save(set), null);
  }

  @Transactional(transactionManager = "mongoTransactionManager")
  public FlashcardDtos.SetResponse createSetWithInitialCards(FlashcardDtos.CreateSetRequest request,
      List<FlashcardDtos.CardRequest> initialCards, String teacherId) {
    if (initialCards == null || initialCards.isEmpty()
        || initialCards.stream().anyMatch(card -> card == null
            || !StringUtils.hasText(card.getFrontContent()) || !StringUtils.hasText(card.getBackContent()))) {
      throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    }
    validateSchedule(request.getStartDate(), request.getEndDate());
    validateTeacherRoadmapAccess(request.getRoadmapId(), teacherId);
    List<FlashcardSet.Card> cards = new ArrayList<>();
    for (int index = 0; index < initialCards.size(); index++) {
      FlashcardDtos.CardRequest card = initialCards.get(index);
      cards.add(FlashcardSet.Card.builder().id(UUID.randomUUID().toString())
          .frontContent(card.getFrontContent().trim()).backContent(card.getBackContent().trim())
          .hint(trimToNull(card.getHint())).orderIndex(index).build());
    }
    FlashcardSet set = FlashcardSet.builder().title(request.getTitle().trim())
        .description(trimToNull(request.getDescription())).teacherId(teacherId).libraryListed(false)
        .roadmapId(trimToNull(request.getRoadmapId())).nodeId(null).visible(false).cards(cards).build();
    return toSetResponse(setRepository.save(set), null);
  }

  @Transactional
  public FlashcardDtos.SetResponse createLibrarySet(String title, String description, String teacherId) {
    if (!StringUtils.hasText(title) || title.trim().length() > 255
        || (description != null && description.length() > 2000)) {
      throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    }
    FlashcardSet set = FlashcardSet.builder().title(title.trim()).description(trimToNull(description))
        .teacherId(teacherId).libraryListed(true).visible(false).cards(new ArrayList<>()).build();
    return toSetResponse(setRepository.save(set), null);
  }

  @Transactional(transactionManager = "mongoTransactionManager")
  public FlashcardDtos.SetResponse createLibrarySetWithInitialCards(String title, String description,
      List<FlashcardDtos.CardRequest> initialCards, String teacherId) {
    if (!StringUtils.hasText(title) || title.trim().length() > 255
        || (description != null && description.length() > 2000)
        || initialCards == null || initialCards.isEmpty()
        || initialCards.stream().anyMatch(card -> card == null || !StringUtils.hasText(card.getFrontContent())
            || !StringUtils.hasText(card.getBackContent()))) {
      throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    }
    List<FlashcardSet.Card> cards = new ArrayList<>();
    for (int index = 0; index < initialCards.size(); index++) {
      var card = initialCards.get(index);
      if (card.getFrontContent().trim().length() > 4000 || card.getBackContent().trim().length() > 4000
          || (card.getHint() != null && card.getHint().length() > 1000)) {
        throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
      }
      cards.add(FlashcardSet.Card.builder().id(UUID.randomUUID().toString())
          .frontContent(card.getFrontContent().trim()).backContent(card.getBackContent().trim())
          .hint(trimToNull(card.getHint())).orderIndex(index).build());
    }
    FlashcardSet set = FlashcardSet.builder().title(title.trim()).description(trimToNull(description))
        .teacherId(teacherId).libraryListed(true).visible(false).cards(cards).build();
    return toSetResponse(setRepository.save(set), null);
  }

  @Transactional(readOnly = true)
  public List<FlashcardDtos.SetResponse> getTeacherSets(String teacherId, String roadmapId) {
    List<FlashcardSet> sets = StringUtils.hasText(roadmapId)
        ? setRepository.findByTeacherIdAndRoadmapIdAndDeletedFalseOrderByCreatedAtDesc(teacherId, roadmapId)
        : setRepository.findByTeacherIdAndDeletedFalseOrderByCreatedAtDesc(teacherId);
    return sets.stream().map(set -> toSetResponse(set, null)).toList();
  }

  @Transactional(readOnly = true)
  public FlashcardDtos.SetResponse getTeacherSet(String setId, String teacherId) {
    FlashcardSet set = findSet(setId);
    validateOwnership(set, teacherId);
    return toSetResponse(set, null);
  }

  @Transactional(readOnly = true)
  public FlashcardDtos.SetResponse getPublishedSetForRoadmap(String setId, String roadmapId) {
    if (!isAttachedToCurrentPublishedRoadmap(roadmapId, setId)) {
      throw new AppException(ErrorCode.FLASHCARD_SET_NOT_AVAILABLE);
    }
    return toSetResponse(findSet(setId), null);
  }

  @Transactional(readOnly = true)
  public List<FlashcardDtos.SetResponse> getPublishedSetsForRoadmap(String roadmapId, String studentId) {
    RoadmapPublishedResponse current = roadmapVersions.getCurrent(roadmapId);
    if (current == null || current.attachments() == null) return List.of();
    return current.attachments().stream()
        .filter(item -> item.getAssetType() == RoadmapActivityAttachment.AssetType.FLASHCARD)
        .map(RoadmapActivityAttachment::getAssetId)
        .filter(StringUtils::hasText)
        .distinct()
        .map(setId -> setRepository.findByIdAndDeletedFalse(setId).orElse(null))
        .filter(Objects::nonNull)
        .map(set -> toSetResponse(set, buildStudentSummary(set.getId(), studentId)))
        .toList();
  }

  @Transactional
  public FlashcardDtos.SessionResponse startPublishedSession(String setId, String roadmapId, String studentId) {
    if (!isAttachedToCurrentPublishedRoadmap(roadmapId, setId)) {
      throw new AppException(ErrorCode.FLASHCARD_SET_NOT_AVAILABLE);
    }
    FlashcardSet set = findSet(setId);
    if (!hasCards(set) || !isWithinSchedule(set, LocalDateTime.now())) {
      throw new AppException(ErrorCode.FLASHCARD_SET_NOT_AVAILABLE);
    }
    return startOrResumeSession(set, studentId);
  }

  @Transactional
  public FlashcardDtos.SetResponse duplicateSet(String setId, FlashcardDtos.DuplicateSetRequest request, String teacherId) {
    FlashcardSet source = findSet(setId);
    validateOwnership(source, teacherId);
    if (request == null || !StringUtils.hasText(request.title()) || !StringUtils.hasText(request.requestId())) throw new AppException(ErrorCode.METHOD_ARGUMENT_NOT_VALID);
    var reservation = duplicateRequests.reserve("FLASHCARD", setId, teacherId, request.title().trim(), request.requestId());
    if (reservation.isReplay()) return toSetResponse(findSet(reservation.existingAssetId()), null);
    List<FlashcardSet.Card> cards = source.getCards() == null ? List.of() : source.getCards().stream()
        .map(card -> FlashcardSet.Card.builder().id(UUID.randomUUID().toString())
            .frontContent(card.getFrontContent()).backContent(card.getBackContent()).hint(card.getHint())
            .orderIndex(card.getOrderIndex()).build()).toList();
    FlashcardSet copy = FlashcardSet.builder().title(request.title().trim())
        .description(source.getDescription()).teacherId(teacherId).visible(false).libraryListed(false)
        .cards(new ArrayList<>(cards)).build();
    FlashcardSet saved = null;
    try {
      saved = setRepository.save(copy);
      duplicateRequests.complete(reservation, saved.getId());
      return toSetResponse(saved, null);
    } catch (RuntimeException failure) {
      if (saved != null && saved.getId() != null) setRepository.deleteById(saved.getId());
      duplicateRequests.abandon(reservation);
      throw failure;
    }
  }

  @Transactional
  public FlashcardDtos.SetResponse updateSet(
      String setId, FlashcardDtos.UpdateSetRequest request, String teacherId) {
    FlashcardSet set = findSet(setId);
    validateOwnership(set, teacherId);
    if (set.getKnowledgeCheckPublicationId() != null) throw new AppException(ErrorCode.INVALID_REQUEST);
    assertAssetMutable(setId);
    String nextRoadmapId = request.getRoadmapId() != null ? request.getRoadmapId() : set.getRoadmapId();
    validateTeacherRoadmapAccess(nextRoadmapId, teacherId);
    LocalDateTime nextStart = request.getStartDate() != null ? request.getStartDate() : set.getStartDate();
    LocalDateTime nextEnd = request.getEndDate() != null ? request.getEndDate() : set.getEndDate();
    validateSchedule(nextStart, nextEnd);
    if (request.getTitle() != null) set.setTitle(request.getTitle().trim());
    if (request.getDescription() != null) set.setDescription(trimToNull(request.getDescription()));
    if (request.getRoadmapId() != null) set.setRoadmapId(trimToNull(request.getRoadmapId()));
    if (request.getNodeId() != null) set.setNodeId(trimToNull(request.getNodeId()));
    if (request.getStartDate() != null) set.setStartDate(request.getStartDate());
    if (request.getEndDate() != null) set.setEndDate(request.getEndDate());
    return toSetResponse(setRepository.save(set), null);
  }

  @Transactional
  public FlashcardDtos.SetResponse toggleVisibility(String setId, boolean visible, String teacherId) {
    FlashcardSet set = findSet(setId);
    validateOwnership(set, teacherId);
    assertAssetMutable(setId);
    if (visible && (set.getCards() == null || set.getCards().isEmpty())) {
      throw new AppException(ErrorCode.INVALID_REQUEST);
    }
    set.setVisible(visible);
    return toSetResponse(setRepository.save(set), null);
  }

  @Transactional
  public void deleteSet(String setId, String teacherId) {
    FlashcardSet set = findSet(setId);
    validateOwnership(set, teacherId);
    if (set.getKnowledgeCheckPublicationId() != null) throw new AppException(ErrorCode.INVALID_REQUEST);
    assertAssetMutable(setId);
    set.setDeleted(true);
    set.setDeletedAt(LocalDateTime.now());
    set.setDeletedBy(teacherId);
    setRepository.save(set);
  }

  @Transactional
  public FlashcardDtos.SetResponse addCard(
      String setId, FlashcardDtos.CardRequest request, String teacherId) {
    FlashcardSet set = editableSet(setId, teacherId);
    List<FlashcardSet.Card> cards = mutableCards(set);
    cards.add(FlashcardSet.Card.builder()
        .id(UUID.randomUUID().toString())
        .frontContent(request.getFrontContent().trim())
        .backContent(request.getBackContent().trim())
        .hint(trimToNull(request.getHint()))
        .orderIndex(cards.size())
        .build());
    return toSetResponse(setRepository.save(set), null);
  }

  @Transactional
  public FlashcardDtos.SetResponse updateCard(
      String setId, String cardId, FlashcardDtos.CardRequest request, String teacherId) {
    FlashcardSet set = editableSet(setId, teacherId);
    FlashcardSet.Card card = findCard(set, cardId);
    card.setFrontContent(request.getFrontContent().trim());
    card.setBackContent(request.getBackContent().trim());
    card.setHint(trimToNull(request.getHint()));
    return toSetResponse(setRepository.save(set), null);
  }

  @Transactional
  public FlashcardDtos.SetResponse deleteCard(String setId, String cardId, String teacherId) {
    FlashcardSet set = editableSet(setId, teacherId);
    boolean removed = mutableCards(set).removeIf(card -> Objects.equals(card.getId(), cardId));
    if (!removed) throw new AppException(ErrorCode.FLASHCARD_CARD_NOT_FOUND);
    normalizeOrder(set.getCards());
    return toSetResponse(setRepository.save(set), null);
  }

  @Transactional
  public FlashcardDtos.SetResponse reorderCards(
      String setId, FlashcardDtos.ReorderRequest request, String teacherId) {
    FlashcardSet set = editableSet(setId, teacherId);
    Map<String, FlashcardSet.Card> byId = set.getCards().stream()
        .collect(Collectors.toMap(FlashcardSet.Card::getId, Function.identity()));
    if (request.getCardIds().size() != byId.size()
        || !byId.keySet().equals(new LinkedHashSet<>(request.getCardIds()))) {
      throw new AppException(ErrorCode.INVALID_REQUEST);
    }
    List<FlashcardSet.Card> ordered = new ArrayList<>();
    request.getCardIds().forEach(id -> ordered.add(byId.get(id)));
    normalizeOrder(ordered);
    set.setCards(ordered);
    return toSetResponse(setRepository.save(set), null);
  }

  @Transactional
  public FlashcardDtos.ImportResponse importCards(
      String setId, MultipartFile file, boolean replace, String teacherId) {
    FlashcardSet set = editableSet(setId, teacherId);
    List<String> errors = new ArrayList<>();
    List<FlashcardSet.Card> imported = parseImport(file, errors);
    if (imported.isEmpty()) {
      throw new AppException(ErrorCode.FLASHCARD_IMPORT_INVALID);
    }
    if (replace) set.setCards(new ArrayList<>());
    List<FlashcardSet.Card> target = mutableCards(set);
    Set<String> existingPairs = target.stream()
        .map(card -> duplicateKey(card.getFrontContent(), card.getBackContent()))
        .collect(Collectors.toSet());
    int importedCount = 0;
    for (FlashcardSet.Card card : imported) {
      if (!existingPairs.add(duplicateKey(card.getFrontContent(), card.getBackContent()))) {
        errors.add("Skipped duplicate card: " + card.getFrontContent());
        continue;
      }
      card.setOrderIndex(target.size());
      target.add(card);
      importedCount++;
    }
    FlashcardSet saved = setRepository.save(set);
    return FlashcardDtos.ImportResponse.builder()
        .importedCount(importedCount)
        .skippedCount(errors.size())
        .errors(errors)
        .flashcardSet(toSetResponse(saved, null))
        .build();
  }

  @Transactional(readOnly = true)
  public List<FlashcardDtos.SetResponse> getAvailableSets(String studentId) {
    List<String> roadmapIds = roadMapRepository.findByPermissions_UserIdAndIsDeletedFalse(studentId).stream()
        .map(RoadMap::getId).filter(Objects::nonNull).distinct().toList();
    Map<String, FlashcardSet> available = new LinkedHashMap<>();
    Set<String> explicitlyAttachedIds = new LinkedHashSet<>();
    LocalDateTime now = LocalDateTime.now();
    if (!roadmapIds.isEmpty()) {
      setRepository.findByRoadmapIdInAndVisibleTrueAndDeletedFalseOrderByCreatedAtDesc(roadmapIds)
          .forEach(set -> available.put(set.getId(), set));
      for (String roadmapId : roadmapIds) {
        RoadmapPublishedCurrent current = mongo.findById(roadmapId, RoadmapPublishedCurrent.class);
        if (current == null || current.getAttachments() == null) continue;
        current.getAttachments().stream().filter(item -> item.getAssetType() == RoadmapActivityAttachment.AssetType.FLASHCARD)
            .map(RoadmapActivityAttachment::getAssetId).map(setRepository::findById).flatMap(java.util.Optional::stream)
            .forEach(set -> {
              available.put(set.getId(), set);
              explicitlyAttachedIds.add(set.getId());
            });
      }
    }
    List<FlashcardDtos.SetResponse> result = new ArrayList<>(available.values().stream().filter(set -> !Boolean.TRUE.equals(set.getDeleted()))
        .filter(set -> (hasCards(set) || explicitlyAttachedIds.contains(set.getId())) && isWithinSchedule(set, now))
        .map(set -> toSetResponse(set, buildStudentSummary(set.getId(), studentId))).toList());
    for (ClassRoadmapAllocation allocation : findLearnerAllocations(studentId)) {
      List<ClassActivityPlacement> local = placements.listForLearner(allocation.getClassId(), allocation.getId(), studentId);
      Set<String> overridden = local.stream().filter(ClassActivityPlacement::isOverridesSharedActivity)
          .map(ClassActivityPlacement::getLogicalActivityId).collect(Collectors.toSet());
      Map<String, RoadmapActivityAttachment> scopedIds = new LinkedHashMap<>();
      RoadmapPublishedResponse published = roadmapVersions.getCurrent(allocation.getRoadmapId());
      if (published != null && published.attachments() != null) published.attachments().stream()
          .filter(item -> item.getAssetType() == RoadmapActivityAttachment.AssetType.FLASHCARD && !overridden.contains(item.getLogicalActivityId()))
          .forEach(item -> scopedIds.put(item.getLogicalActivityId(), item));
      local.stream().filter(item -> item.getAssetType() == RoadmapActivityAttachment.AssetType.FLASHCARD)
          .forEach(item -> scopedIds.put(item.getLogicalActivityId(), RoadmapActivityAttachment.builder()
              .logicalActivityId(item.getLogicalActivityId()).assetType(item.getAssetType()).assetId(item.getAssetId()).nodeId(item.getNodeId()).build()));
      Classroom classroom = mongo.findById(allocation.getClassId(), Classroom.class);
      if (scopedIds.isEmpty()) {
        for (FlashcardSet legacy : roadmapVersions.getLegacyClassFlashcards(allocation.getRoadmapId())) {
          var response = toSetResponse(legacy, buildScopedSummary(legacy.getId(), studentId, allocation.getId(), null));
          response.setAllocationId(allocation.getId());
          response.setClassId(allocation.getClassId());
          response.setClassName(classroom == null ? null : classroom.getName());
          response.setRoadmapId(allocation.getRoadmapId());
          response.setRoadmapName(published == null ? "" : published.name());
          result.add(response);
        }
      }
      scopedIds.forEach((logicalId, item) -> setRepository.findByIdAndDeletedFalse(item.getAssetId()).ifPresent(set -> {
        var response = toSetResponse(set, buildScopedSummary(item.getAssetId(), studentId, allocation.getId(), logicalId));
        response.setLogicalActivityId(logicalId);
        response.setAllocationId(allocation.getId()); response.setClassId(allocation.getClassId());
        response.setClassName(classroom == null ? null : classroom.getName());
        response.setRoadmapId(allocation.getRoadmapId()); response.setRoadmapName(published == null ? "" : published.name());
        var schedule = allocations.effectiveSchedule(allocation, item.getNodeId(), logicalId);
        response.setEffectiveStartAt(schedule.startAt()); response.setEffectiveDeadlineAt(schedule.deadlineAt());
        result.add(response);
      }));
    }
    return result;
  }

  @Transactional
  public FlashcardDtos.SessionResponse startSession(String setId, String studentId) {
    FlashcardSet set = findSet(setId);
    validateAvailable(set, studentId);
    return startOrResumeSession(set, studentId);
  }

  @Transactional
  public FlashcardDtos.SessionResponse startSession(String setId, String studentId, String allocationId) {
    return startSession(setId, studentId, allocationId, null);
  }

  @Transactional
  public FlashcardDtos.SessionResponse startSession(String setId, String studentId, String allocationId, String logicalActivityId) {
    if (!StringUtils.hasText(allocationId)) return startSession(setId, studentId);
    if (!StringUtils.hasText(logicalActivityId)) {
      var allocation = allocations.requireLearnerAllocation(allocationId, studentId);
      var legacy = roadmapVersions.getLegacyClassFlashcards(allocation.getRoadmapId()).stream()
          .filter(set -> Objects.equals(setId, set.getId())).findFirst();
      if (legacy.isPresent()) {
        var set = legacy.get();
        var session = sessionRepository.findFirstBySetIdAndStudentIdAndAllocationIdAndStatusOrderByCreatedAtDesc(
            setId, studentId, allocationId, FlashcardStudySession.Status.IN_PROGRESS)
            .orElseGet(() -> sessionRepository.save(FlashcardStudySession.builder().setId(setId).studentId(studentId)
                .allocationId(allocationId).classId(allocation.getClassId()).roadmapId(allocation.getRoadmapId())
                .contentSnapshot(snapshot(set)).startedAt(LocalDateTime.now(java.time.ZoneOffset.UTC)).build()));
        return toSessionResponse(session, sessionSet(session, studentId));
      }
    }
    var access = allocations.requireLearnerActivity(allocationId, logicalActivityId, RoadmapActivityAttachment.AssetType.FLASHCARD, setId, studentId);
    FlashcardStudySession existing = mongo.findOne(Query.query(Criteria.where("setId").is(setId).and("studentId").is(studentId)
        .and("allocationId").is(allocationId).and("logicalActivityId").is(access.logicalActivityId())
        .and("status").is(FlashcardStudySession.Status.IN_PROGRESS).and("deleted").is(false)), FlashcardStudySession.class);
    if (existing != null) return toSessionResponse(existing, sessionSet(existing, studentId));
    FlashcardSet set = findSet(setId);
    if (!hasCards(set)) throw new AppException(ErrorCode.FLASHCARD_SET_NOT_AVAILABLE);
    FlashcardStudySession session = FlashcardStudySession.builder().setId(setId).studentId(studentId)
        .allocationId(allocationId).logicalActivityId(access.logicalActivityId()).classId(access.allocation().getClassId()).roadmapId(access.allocation().getRoadmapId())
        .nodeId(access.nodeId()).contentSnapshot(snapshot(set)).startedAt(LocalDateTime.now(java.time.ZoneOffset.UTC)).build();
    return toSessionResponse(sessionRepository.save(session), session.getContentSnapshot());
  }

  private FlashcardDtos.SessionResponse startOrResumeSession(FlashcardSet set, String studentId) {
    String setId = set.getId();
    FlashcardStudySession session = sessionRepository
        .findFirstBySetIdAndStudentIdAndAllocationIdIsNullAndStatusOrderByCreatedAtDesc(
            setId, studentId, FlashcardStudySession.Status.IN_PROGRESS)
        .orElseGet(() -> sessionRepository.save(FlashcardStudySession.builder()
            .setId(setId).studentId(studentId).startedAt(LocalDateTime.now()).build()));
    return toSessionResponse(session, set);
  }

  @Transactional(readOnly = true)
  public FlashcardDtos.SessionResponse getSession(String sessionId, String studentId) {
    FlashcardStudySession session = sessionRepository.findByIdAndStudentId(sessionId, studentId)
        .orElseThrow(() -> new AppException(ErrorCode.FLASHCARD_SESSION_NOT_FOUND));
    FlashcardSet set = sessionSet(session, studentId);
    if (session.getAllocationId() == null && set.getKnowledgeCheckPublicationId() != null) validateStudentAccess(set, studentId);
    return toSessionResponse(session, set);
  }

  @Transactional
  public FlashcardDtos.SessionResponse rateCard(
      String sessionId, String cardId, FlashcardDtos.RateCardRequest request, String studentId) {
    FlashcardStudySession session = sessionRepository.findByIdAndStudentId(sessionId, studentId)
        .orElseThrow(() -> new AppException(ErrorCode.FLASHCARD_SESSION_NOT_FOUND));
    if (session.getStatus() == FlashcardStudySession.Status.COMPLETED) {
      throw new AppException(ErrorCode.INVALID_REQUEST);
    }
    FlashcardSet set = sessionSet(session, studentId);
    if (session.getAllocationId() == null && set.getKnowledgeCheckPublicationId() != null) validateStudentAccess(set, studentId);
    findCard(set, cardId);
    FlashcardStudySession.CardProgress progress = session.getProgress().stream()
        .filter(item -> Objects.equals(item.getCardId(), cardId))
        .findFirst()
        .orElseGet(() -> {
          FlashcardStudySession.CardProgress item = FlashcardStudySession.CardProgress.builder()
              .cardId(cardId).reviewCount(0).build();
          session.getProgress().add(item);
          return item;
        });
    progress.setRating(request.getRating());
    progress.setReviewCount(progress.getReviewCount() + 1);
    progress.setLastReviewedAt(LocalDateTime.now());
    session.setCurrentIndex(Math.max(0, Math.min(request.getCurrentIndex(), set.getCards().size() - 1)));
    return toSessionResponse(sessionRepository.save(session), set);
  }

  @Transactional
  public FlashcardDtos.SessionResponse completeSession(String sessionId, String studentId) {
    FlashcardStudySession session = sessionRepository.findByIdAndStudentId(sessionId, studentId)
        .orElseThrow(() -> new AppException(ErrorCode.FLASHCARD_SESSION_NOT_FOUND));
    FlashcardSet set = sessionSet(session, studentId);
    if (session.getAllocationId() == null && set.getKnowledgeCheckPublicationId() != null) validateStudentAccess(set, studentId);
    if (session.getAllocationId() != null) {
      if (session.getStatus() == FlashcardStudySession.Status.COMPLETED) return toSessionResponse(session, set);
      if (set.getCards().stream().anyMatch(card -> session.getProgress().stream()
          .noneMatch(progress -> Objects.equals(card.getId(), progress.getCardId()) && progress.getRating() != null)))
        throw new AppException(ErrorCode.INVALID_REQUEST);
      var allocation = allocations.requireLearnerAllocation(session.getAllocationId(), studentId);
      var schedule = allocations.effectiveSchedule(allocation, session.getNodeId(), session.getLogicalActivityId());
      session.setEffectiveDeadlineAt(schedule.deadlineAt());
      session.setLate(schedule.deadlineAt() != null && java.time.Instant.now().isAfter(schedule.deadlineAt()));
    }
    session.setStatus(FlashcardStudySession.Status.COMPLETED);
    session.setCompletedAt(LocalDateTime.now());
    return toSessionResponse(sessionRepository.save(session), set);
  }

  @Transactional(readOnly = true)
  public FlashcardDtos.AnalyticsResponse analytics(String setId, String teacherId) {
    FlashcardSet set = findSet(setId);
    validateOwnership(set, teacherId);
    List<FlashcardStudySession> sessions = sessionRepository.findBySetId(setId);
    List<FlashcardStudySession.CardProgress> ratings = sessions.stream()
        .flatMap(session -> session.getProgress().stream()).toList();
    long remembered = ratings.stream().filter(p -> p.getRating() == FlashcardStudySession.Rating.REMEMBERED).count();
    long hard = ratings.stream().filter(p -> p.getRating() == FlashcardStudySession.Rating.HARD).count();
    long notYet = ratings.stream().filter(p -> p.getRating() == FlashcardStudySession.Rating.NOT_YET).count();
    return FlashcardDtos.AnalyticsResponse.builder()
        .totalSessions(sessions.size())
        .completedSessions(sessions.stream().filter(s -> s.getStatus() == FlashcardStudySession.Status.COMPLETED).count())
        .uniqueStudents(sessions.stream().map(FlashcardStudySession::getStudentId).distinct().count())
        .totalRatings(ratings.size())
        .rememberedRatings(remembered)
        .hardRatings(hard)
        .notYetRatings(notYet)
        .rememberedRate(ratings.isEmpty() ? 0 : Math.round(remembered * 1000.0 / ratings.size()) / 10.0)
        .build();
  }

  private FlashcardSet editableSet(String setId, String teacherId) {
    FlashcardSet set = findSet(setId);
    validateOwnership(set, teacherId);
    if (set.getKnowledgeCheckPublicationId() != null) throw new AppException(ErrorCode.INVALID_REQUEST);
    assertAssetMutable(setId);
    if (Boolean.TRUE.equals(set.getVisible())) throw new AppException(ErrorCode.INVALID_REQUEST);
    return set;
  }

  private void assertAssetMutable(String setId) {
    if (!assetMutationGuard.isMutable(RoadmapActivityAttachment.AssetType.FLASHCARD, setId)) {
      throw new com.techmap.learning.exception.AppException(com.techmap.learning.exception.ErrorCode.LEARNING_ASSET_IMMUTABLE);
    }
  }

  private FlashcardSet findSet(String setId) {
    return setRepository.findByIdAndDeletedFalse(setId)
        .orElseThrow(() -> new AppException(ErrorCode.FLASHCARD_SET_NOT_FOUND));
  }

  private FlashcardSet.Card findCard(FlashcardSet set, String cardId) {
    return set.getCards().stream().filter(card -> Objects.equals(card.getId(), cardId)).findFirst()
        .orElseThrow(() -> new AppException(ErrorCode.FLASHCARD_CARD_NOT_FOUND));
  }

  private List<FlashcardSet.Card> mutableCards(FlashcardSet set) {
    if (set.getCards() == null) set.setCards(new ArrayList<>());
    return set.getCards();
  }

  private void validateOwnership(FlashcardSet set, String teacherId) {
    if (!Objects.equals(set.getTeacherId(), teacherId)) {
      throw new AppException(ErrorCode.FLASHCARD_SET_NOT_OWNED);
    }
  }

  private void validateTeacherRoadmapAccess(String roadmapId, String teacherId) {
    if (!StringUtils.hasText(roadmapId)) return;
    RoadMap roadmap = roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)
        .orElseThrow(() -> new AppException(ErrorCode.INVALID_REQUEST));
    boolean allowed = Objects.equals(roadmap.getOwnerId(), teacherId)
        || roadmap.getPermissions().stream().anyMatch(permission -> Objects.equals(permission.getUserId(), teacherId)
            && (permission.getPermission() == ERoadMapPermission.EDIT
                || permission.getPermission() == ERoadMapPermission.OWNER));
    if (!allowed) throw new AppException(ErrorCode.ACCESS_DENIED);
  }

  private void validateAvailable(FlashcardSet set, String studentId) {
    LocalDateTime now = LocalDateTime.now();
    if (!isPublishedOrPlacedForStudent(set, studentId) || !hasCards(set) || !isWithinSchedule(set, now)) {
      throw new AppException(ErrorCode.FLASHCARD_SET_NOT_AVAILABLE);
    }
  }

  private void validateStudentAccess(FlashcardSet set, String studentId) {
    if (!isPublishedOrPlacedForStudent(set, studentId)) {
      throw new AppException(ErrorCode.ACCESS_DENIED);
    }
  }

  private boolean isPublishedOrPlacedForStudent(FlashcardSet set, String studentId) {
    if (StringUtils.hasText(set.getRoadmapId())) {
      RoadMap roadmap = roadMapRepository.findByIdAndIsDeletedFalse(set.getRoadmapId()).orElse(null);
      boolean hasRoadmapAccess = roadmap != null && roadmap.getPermissions() != null && roadmap.getPermissions().stream()
          .anyMatch(permission -> Objects.equals(permission.getUserId(), studentId));
      if (hasRoadmapAccess) {
        var current = roadmapVersions.getCurrent(set.getRoadmapId());
        if (current != null && current.attachments() != null && current.attachments().stream().anyMatch(item ->
            item.getAssetType() == RoadmapActivityAttachment.AssetType.FLASHCARD && Objects.equals(item.getAssetId(), set.getId()))) return true;
        if (Boolean.TRUE.equals(set.getVisible())) return true; // Legacy visible assets remain readable.
      }
    }
    return false; // Class-only access must supply allocationId; it never creates self-study evidence.
  }

  private boolean isAttachedToCurrentPublishedRoadmap(String roadmapId, String setId) {
    if (!StringUtils.hasText(roadmapId) || !StringUtils.hasText(setId)) return false;
    RoadmapPublishedResponse current = roadmapVersions.getCurrent(roadmapId);
    return current != null && current.attachments() != null && current.attachments().stream().anyMatch(item ->
        item.getAssetType() == RoadmapActivityAttachment.AssetType.FLASHCARD
            && Objects.equals(item.getAssetId(), setId));
  }

  private List<ClassRoadmapAllocation> findLearnerAllocations(String studentId) {
    List<String> classIds = mongo.find(Query.query(Criteria.where("students.userId").is(studentId)), Classroom.class)
        .stream().map(Classroom::getId).filter(Objects::nonNull).toList();
    if (classIds.isEmpty()) return List.of();
    return mongo.find(Query.query(Criteria.where("classId").in(classIds)), ClassRoadmapAllocation.class).stream()
        .filter(allocation -> com.techmap.classes.ClassAllocationAudience.includes(mongo, allocation,
            mongo.findById(allocation.getClassId(), Classroom.class), studentId)
            && (allocation.getStartAt() == null || !java.time.Instant.now().isBefore(allocation.getStartAt()))).toList();
  }

  private boolean hasCards(FlashcardSet set) { return set.getCards() != null && !set.getCards().isEmpty(); }

  private boolean isWithinSchedule(FlashcardSet set, LocalDateTime now) {
    return (set.getStartDate() == null || !set.getStartDate().isAfter(now))
        && (set.getEndDate() == null || !set.getEndDate().isBefore(now));
  }

  private void validateSchedule(LocalDateTime start, LocalDateTime end) {
    if (start != null && end != null && !start.isBefore(end)) {
      throw new AppException(ErrorCode.INVALID_SCHEDULE);
    }
  }

  private FlashcardDtos.SetResponse toSetResponse(FlashcardSet set, FlashcardDtos.SessionSummary summary) {
    List<FlashcardDtos.CardResponse> cards = set.getCards() == null ? List.of() : set.getCards().stream()
        .sorted(Comparator.comparing(FlashcardSet.Card::getOrderIndex, Comparator.nullsLast(Integer::compareTo)))
        .map(card -> FlashcardDtos.CardResponse.builder()
            .id(card.getId()).frontContent(card.getFrontContent()).backContent(card.getBackContent())
            .hint(card.getHint()).orderIndex(card.getOrderIndex()).build())
        .toList();
    String roadmapName = StringUtils.hasText(set.getRoadmapId())
        ? roadMapRepository.findByIdAndIsDeletedFalse(set.getRoadmapId()).map(RoadMap::getName).orElse("") : "";
    return FlashcardDtos.SetResponse.builder()
        .knowledgeCheckPublicationId(set.getKnowledgeCheckPublicationId())
        .id(set.getId()).title(set.getTitle()).description(set.getDescription()).teacherId(set.getTeacherId())
        .roadmapId(set.getRoadmapId()).roadmapName(roadmapName).nodeId(set.getNodeId()).visible(set.getVisible())
        .startDate(set.getStartDate()).endDate(set.getEndDate()).createdAt(set.getCreatedAt())
        .updatedAt(set.getUpdatedAt()).cards(cards).cardCount(cards.size()).progress(summary).build();
  }

  private FlashcardDtos.SessionResponse toSessionResponse(FlashcardStudySession session, FlashcardSet set) {
    List<FlashcardDtos.ProgressResponse> progress = session.getProgress().stream()
        .map(item -> FlashcardDtos.ProgressResponse.builder().cardId(item.getCardId()).rating(item.getRating())
            .reviewCount(item.getReviewCount()).lastReviewedAt(item.getLastReviewedAt()).build()).toList();
    var response = FlashcardDtos.SessionResponse.builder()
        .id(session.getId()).setId(session.getSetId()).studentId(session.getStudentId()).status(session.getStatus())
        .allocationId(session.getAllocationId()).classId(session.getClassId()).roadmapId(session.getRoadmapId())
        .logicalActivityId(session.getLogicalActivityId())
        .effectiveDeadlineAt(session.getEffectiveDeadlineAt()).late(session.getLate())
        .currentIndex(session.getCurrentIndex()).startedAt(session.getStartedAt()).completedAt(session.getCompletedAt())
        .progress(progress).flashcardSet(toSetResponse(set, null)).build();
    if (session.getAllocationId() != null) {
      response.getFlashcardSet().setAllocationId(session.getAllocationId());
      response.getFlashcardSet().setLogicalActivityId(session.getLogicalActivityId());
      response.getFlashcardSet().setClassId(session.getClassId());
      response.getFlashcardSet().setRoadmapId(session.getRoadmapId());
      response.getFlashcardSet().setRoadmapName(session.getRoadmapName());
    }
    return response;
  }

  private FlashcardSet sessionSet(FlashcardStudySession session, String studentId) {
    if (session.getAllocationId() == null) return findSet(session.getSetId());
    var allocation = allocations.requireLearnerAllocation(session.getAllocationId(), studentId);
    var frozen = session.getContentSnapshot() != null ? session.getContentSnapshot() : session.getSetSnapshot();
    if (!Objects.equals(allocation.getRoadmapId(), session.getRoadmapId()) || frozen == null
        || !Objects.equals(session.getSetId(), frozen.getId())) throw new AppException(ErrorCode.FLASHCARD_SESSION_NOT_FOUND);
    return frozen;
  }

  private FlashcardSet snapshot(FlashcardSet source) {
    FlashcardSet copy = FlashcardSet.builder().title(source.getTitle()).description(source.getDescription())
        .knowledgeCheckPublicationId(source.getKnowledgeCheckPublicationId())
        .teacherId(source.getTeacherId()).roadmapId(source.getRoadmapId()).nodeId(source.getNodeId()).visible(source.getVisible())
        .cards(source.getCards().stream().map(card -> FlashcardSet.Card.builder().id(card.getId())
            .frontContent(card.getFrontContent()).backContent(card.getBackContent()).hint(card.getHint()).orderIndex(card.getOrderIndex()).build()).toList()).build();
    copy.setId(source.getId()); return copy;
  }

  private FlashcardDtos.SessionSummary buildScopedSummary(String setId, String studentId, String allocationId, String logicalActivityId) {
    return summarize(mongo.find(Query.query(Criteria.where("setId").is(setId).and("studentId").is(studentId)
        .and("allocationId").is(allocationId).and("logicalActivityId").is(logicalActivityId).and("deleted").is(false)), FlashcardStudySession.class));
  }

  private FlashcardDtos.SessionSummary buildStudentSummary(String setId, String studentId) {
    return summarize(sessionRepository.findBySetIdAndStudentId(setId, studentId).stream().filter(session -> session.getAllocationId() == null).toList());
  }

  private FlashcardDtos.SessionSummary summarize(List<FlashcardStudySession> sessions) {
    FlashcardStudySession active = sessions.stream()
        .filter(session -> session.getStatus() == FlashcardStudySession.Status.IN_PROGRESS).findFirst().orElse(null);
    FlashcardStudySession latest = active != null ? active : sessions.stream()
        .max(Comparator.comparing(FlashcardStudySession::getCreatedAt, Comparator.nullsFirst(LocalDateTime::compareTo)))
        .orElse(null);
    int reviewed = latest == null ? 0 : latest.getProgress().size();
    int remembered = latest == null ? 0 : (int) latest.getProgress().stream()
        .filter(item -> item.getRating() == FlashcardStudySession.Rating.REMEMBERED).count();
    return FlashcardDtos.SessionSummary.builder().started(!sessions.isEmpty())
        .completed(sessions.stream().anyMatch(s -> s.getStatus() == FlashcardStudySession.Status.COMPLETED))
        .reviewedCards(reviewed).rememberedCards(remembered)
        .activeSessionId(active != null ? active.getId() : null).build();
  }

  private List<FlashcardSet.Card> parseImport(MultipartFile file, List<String> errors) {
    if (file == null || file.isEmpty() || file.getSize() > 5 * 1024 * 1024) {
      throw new AppException(ErrorCode.FLASHCARD_IMPORT_INVALID);
    }
    String name = Objects.requireNonNullElse(file.getOriginalFilename(), "").toLowerCase();
    try {
      if (name.endsWith(".csv")) return parseCsv(file, errors);
      if (name.endsWith(".xlsx") || name.endsWith(".xls")) return parseWorkbook(file, errors);
    } catch (Exception exception) {
      throw new AppException(ErrorCode.FLASHCARD_IMPORT_INVALID);
    }
    throw new AppException(ErrorCode.FLASHCARD_IMPORT_INVALID);
  }

  private List<FlashcardSet.Card> parseWorkbook(MultipartFile file, List<String> errors) throws Exception {
    List<FlashcardSet.Card> cards = new ArrayList<>();
    try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
      Sheet sheet = workbook.getSheetAt(0);
      DataFormatter formatter = new DataFormatter();
      int lastRow = Math.min(sheet.getLastRowNum(), MAX_IMPORT_ROWS);
      for (int index = 1; index <= lastRow; index++) {
        Row row = sheet.getRow(index);
        if (row == null) continue;
        addImportedCard(cards, errors, index + 1, formatter.formatCellValue(row.getCell(0)),
            formatter.formatCellValue(row.getCell(1)), formatter.formatCellValue(row.getCell(2)));
      }
      if (sheet.getLastRowNum() > MAX_IMPORT_ROWS) errors.add("Only the first 500 data rows were imported.");
    }
    return cards;
  }

  private List<FlashcardSet.Card> parseCsv(MultipartFile file, List<String> errors) throws Exception {
    List<FlashcardSet.Card> cards = new ArrayList<>();
    try (BufferedReader reader = new BufferedReader(
        new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
      String line;
      int row = 0;
      while ((line = reader.readLine()) != null && row <= MAX_IMPORT_ROWS) {
        row++;
        if (row == 1) continue;
        List<String> values = parseCsvLine(line);
        addImportedCard(cards, errors, row, valueAt(values, 0), valueAt(values, 1), valueAt(values, 2));
      }
      if (line != null) errors.add("Only the first 500 data rows were imported.");
    }
    return cards;
  }

  private List<String> parseCsvLine(String line) {
    List<String> values = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < line.length(); i++) {
      char ch = line.charAt(i);
      if (ch == '"' && quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') {
        current.append('"'); i++;
      } else if (ch == '"') {
        quoted = !quoted;
      } else if (ch == ',' && !quoted) {
        values.add(current.toString()); current.setLength(0);
      } else current.append(ch);
    }
    values.add(current.toString());
    return values;
  }

  private void addImportedCard(
      List<FlashcardSet.Card> cards, List<String> errors, int row, String front, String back, String hint) {
    front = front == null ? "" : front.trim();
    back = back == null ? "" : back.trim();
    if (front.isBlank() && back.isBlank()) return;
    if (front.isBlank() || back.isBlank()) {
      errors.add("Row " + row + ": Front and Back are required."); return;
    }
    if (front.length() > 4000 || back.length() > 4000 || (hint != null && hint.length() > 1000)) {
      errors.add("Row " + row + ": Content exceeds the allowed length."); return;
    }
    cards.add(FlashcardSet.Card.builder().id(UUID.randomUUID().toString()).frontContent(front)
        .backContent(back).hint(trimToNull(hint)).orderIndex(cards.size()).build());
  }

  private void normalizeOrder(List<FlashcardSet.Card> cards) {
    for (int index = 0; index < cards.size(); index++) cards.get(index).setOrderIndex(index);
  }

  private String duplicateKey(String front, String back) {
    return front.trim().toLowerCase() + "\u0000" + back.trim().toLowerCase();
  }

  private String trimToNull(String value) {
    return StringUtils.hasText(value) ? value.trim() : null;
  }

  private String valueAt(List<String> values, int index) {
    return index < values.size() ? values.get(index) : "";
  }
}
