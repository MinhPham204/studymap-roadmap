package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.request.glossary.CreateGlossaryEntryRequest;
import com.techmap.roadmap.dto.request.glossary.UpdateGlossaryEntryRequest;
import com.techmap.roadmap.dto.response.glossary.GlossaryEntryResponse;
import com.techmap.roadmap.entity.GlossaryEntry;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.mapper.GlossaryEntryMapper;
import com.techmap.roadmap.repository.impl.GlossaryEntryRepository;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.IRoadmapGlossaryService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import com.techmap.shared.utils.AuthenticationUtil;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Transactional
public class RoadmapGlossaryService implements IRoadmapGlossaryService {

  Pattern DIACRITICS = Pattern.compile("\\p{M}+");

  GlossaryEntryRepository glossaryEntryRepository;
  RoadMapRepository roadMapRepository;
  GlossaryEntryMapper glossaryEntryMapper;

  @Override
  public GlossaryEntryResponse createGlossaryEntry(String roadmapId, CreateGlossaryEntryRequest request) {
    RoadMap roadmap = getEditableRoadmap(roadmapId);
    String normalizedTerm = normalizeTerm(request.term());

    glossaryEntryRepository.findByRoadmapIdAndNormalizedTermAndIsDeletedFalse(roadmapId, normalizedTerm)
        .ifPresent(existing -> {
          throw new AppException(ErrorCode.GLOSSARY_ENTRY_ALREADY_EXISTS);
        });

    GlossaryEntry glossaryEntry = glossaryEntryMapper.toGlossaryEntry(request);
    glossaryEntry.setRoadmapId(roadmap.getId());
    glossaryEntry.setCreatedBy(AuthenticationUtil.getUserIdFromToken());
    glossaryEntry.setTerm(cleanTerm(request.term()));
    glossaryEntry.setNormalizedTerm(normalizedTerm);
    glossaryEntry.setDefinition(cleanDefinition(request.definition()));
    glossaryEntry.setIsDeleted(false);

    return glossaryEntryMapper.toGlossaryEntryResponse(glossaryEntryRepository.save(glossaryEntry));
  }

  @Override
  public GlossaryEntryResponse updateGlossaryEntry(String roadmapId, String entryId, UpdateGlossaryEntryRequest request) {
    getEditableRoadmap(roadmapId);

    GlossaryEntry glossaryEntry = glossaryEntryRepository.findByIdAndIsDeletedFalse(entryId)
        .orElseThrow(() -> new AppException(ErrorCode.GLOSSARY_ENTRY_NOT_FOUND));

    if (!Objects.equals(glossaryEntry.getRoadmapId(), roadmapId)) {
      throw new AppException(ErrorCode.GLOSSARY_ENTRY_NOT_FOUND);
    }

    String normalizedTerm = normalizeTerm(request.term());
    glossaryEntryRepository.findByRoadmapIdAndNormalizedTermAndIsDeletedFalse(roadmapId, normalizedTerm)
        .ifPresent(existing -> {
          if (!Objects.equals(existing.getId(), entryId)) {
            throw new AppException(ErrorCode.GLOSSARY_ENTRY_ALREADY_EXISTS);
          }
        });

    glossaryEntryMapper.updateGlossaryEntryFromRequest(request, glossaryEntry);
    glossaryEntry.setTerm(cleanTerm(request.term()));
    glossaryEntry.setNormalizedTerm(normalizedTerm);
    glossaryEntry.setDefinition(cleanDefinition(request.definition()));

    return glossaryEntryMapper.toGlossaryEntryResponse(glossaryEntryRepository.save(glossaryEntry));
  }

  @Override
  public void deleteGlossaryEntry(String roadmapId, String entryId) {
    getEditableRoadmap(roadmapId);

    GlossaryEntry glossaryEntry = glossaryEntryRepository.findByIdAndIsDeletedFalse(entryId)
        .orElseThrow(() -> new AppException(ErrorCode.GLOSSARY_ENTRY_NOT_FOUND));

    if (!Objects.equals(glossaryEntry.getRoadmapId(), roadmapId)) {
      throw new AppException(ErrorCode.GLOSSARY_ENTRY_NOT_FOUND);
    }

    glossaryEntry.setIsDeleted(true);
    glossaryEntryRepository.save(glossaryEntry);
  }

  @Override
  @Transactional(readOnly = true)
  public List<GlossaryEntryResponse> getGlossaryEntries(String roadmapId) {
    getAccessibleRoadmap(roadmapId);
    return glossaryEntryRepository.findByRoadmapIdAndIsDeletedFalseOrderByNormalizedTermAscCreatedDateAsc(roadmapId)
        .stream()
        .map(glossaryEntryMapper::toGlossaryEntryResponse)
        .toList();
  }

  private RoadMap getAccessibleRoadmap(String roadmapId) {
    RoadMap roadMap = roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)
        .orElseThrow(() -> new AppException(ErrorCode.ROADMAP_NOT_EXISTED));

    String userId = AuthenticationUtil.getUserIdFromToken();
    if (Objects.equals(roadMap.getOwnerId(), userId)) {
      return roadMap;
    }

    boolean hasViewAccess = roadMap.getPermissions() != null && roadMap.getPermissions().stream()
        .filter(permission -> Objects.equals(permission.getUserId(), userId))
        .map(RoadMapAccessPermission::getPermission)
        .anyMatch(permission -> permission == ERoadMapPermission.VIEW
            || permission == ERoadMapPermission.EDIT
            || permission == ERoadMapPermission.OWNER);

    if (!hasViewAccess) {
      throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
    }
    return roadMap;
  }

  private RoadMap getEditableRoadmap(String roadmapId) {
    RoadMap roadMap = getAccessibleRoadmap(roadmapId);
    String userId = AuthenticationUtil.getUserIdFromToken();

    if (Objects.equals(roadMap.getOwnerId(), userId)) {
      return roadMap;
    }

    boolean hasEditAccess = roadMap.getPermissions() != null && roadMap.getPermissions().stream()
        .filter(permission -> Objects.equals(permission.getUserId(), userId))
        .map(RoadMapAccessPermission::getPermission)
        .anyMatch(permission -> permission == ERoadMapPermission.EDIT || permission == ERoadMapPermission.OWNER);

    if (!hasEditAccess) {
      throw new AppException(ErrorCode.CANNOT_ACCESS_RESOURCE);
    }
    return roadMap;
  }

  private String cleanTerm(String value) {
    return value == null ? "" : value.trim().replaceAll("\\s+", " ");
  }

  private String cleanDefinition(String value) {
    return value == null ? "" : value.trim();
  }

  private String normalizeTerm(String value) {
    String cleaned = cleanTerm(value).toLowerCase(Locale.ROOT);
    String normalized = Normalizer.normalize(cleaned, Normalizer.Form.NFD);
    return DIACRITICS.matcher(normalized).replaceAll("");
  }
}
