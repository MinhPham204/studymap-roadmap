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
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RoadmapGlossaryServiceTest {

  @Mock
  private GlossaryEntryRepository glossaryEntryRepository;

  @Mock
  private RoadMapRepository roadMapRepository;

  @Mock
  private GlossaryEntryMapper glossaryEntryMapper;

  @InjectMocks
  private RoadmapGlossaryService roadmapGlossaryService;

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void createGlossaryEntry_setsNormalizedTermAndCreator() {
    authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");

    String roadmapId = "roadmap-1";
    RoadMap roadmap = RoadMap.builder()
        .ownerId("teacher-1")
        .permissions(List.of(
            RoadMapAccessPermission.builder()
                .userId("student-1")
                .permission(ERoadMapPermission.VIEW)
                .build()))
        .build();
    roadmap.setId(roadmapId);

    CreateGlossaryEntryRequest request = new CreateGlossaryEntryRequest(
        "  Thuật ngữ AI  ",
        "  Artificial intelligence term  ");

    GlossaryEntry mappedEntry = new GlossaryEntry();
    GlossaryEntryResponse response = GlossaryEntryResponse.builder()
        .id("entry-1")
        .roadmapId(roadmapId)
        .term("Thuật ngữ AI")
        .definition("Artificial intelligence term")
        .createdBy("teacher-1")
        .build();

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadmap));
    when(glossaryEntryRepository.findByRoadmapIdAndNormalizedTermAndIsDeletedFalse(roadmapId, "thuat ngu ai"))
        .thenReturn(Optional.empty());
    when(glossaryEntryMapper.toGlossaryEntry(request)).thenReturn(mappedEntry);
    when(glossaryEntryRepository.save(any(GlossaryEntry.class))).thenAnswer(invocation -> invocation.getArgument(0));
    when(glossaryEntryMapper.toGlossaryEntryResponse(any(GlossaryEntry.class))).thenReturn(response);

    GlossaryEntryResponse result = roadmapGlossaryService.createGlossaryEntry(roadmapId, request);

    ArgumentCaptor<GlossaryEntry> captor = ArgumentCaptor.forClass(GlossaryEntry.class);
    verify(glossaryEntryRepository).save(captor.capture());

    assertThat(captor.getValue().getRoadmapId()).isEqualTo(roadmapId);
    assertThat(captor.getValue().getCreatedBy()).isEqualTo("teacher-1");
    assertThat(captor.getValue().getTerm()).isEqualTo("Thuật ngữ AI");
    assertThat(captor.getValue().getNormalizedTerm()).isEqualTo("thuat ngu ai");
    assertThat(captor.getValue().getDefinition()).isEqualTo("Artificial intelligence term");
    assertThat(result.getId()).isEqualTo("entry-1");
  }

  @Test
  void createGlossaryEntry_rejectsDuplicateNormalizedTerm() {
    authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");

    String roadmapId = "roadmap-1";
    RoadMap roadmap = RoadMap.builder()
        .ownerId("teacher-1")
        .permissions(List.of())
        .build();
    roadmap.setId(roadmapId);

    GlossaryEntry existing = GlossaryEntry.builder()
        .roadmapId(roadmapId)
        .normalizedTerm("binary tree")
        .build();
    existing.setId("entry-1");

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadmap));
    when(glossaryEntryRepository.findByRoadmapIdAndNormalizedTermAndIsDeletedFalse(roadmapId, "binary tree"))
        .thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> roadmapGlossaryService.createGlossaryEntry(
        roadmapId,
        new CreateGlossaryEntryRequest("Binary tree", "Tree of nodes")))
        .isInstanceOfSatisfying(AppException.class,
            exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.GLOSSARY_ENTRY_ALREADY_EXISTS));

    verify(glossaryEntryRepository, never()).save(any(GlossaryEntry.class));
  }

  @Test
  void updateGlossaryEntry_updatesContentAndNormalization() {
    authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");

    String roadmapId = "roadmap-1";
    RoadMap roadmap = RoadMap.builder()
        .ownerId("teacher-1")
        .permissions(List.of())
        .build();
    roadmap.setId(roadmapId);

    GlossaryEntry entry = GlossaryEntry.builder()
        .roadmapId(roadmapId)
        .term("Binary Tree")
        .normalizedTerm("binary tree")
        .definition("Old definition")
        .createdBy("teacher-1")
        .build();
    entry.setId("entry-1");

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadmap));
    when(glossaryEntryRepository.findByIdAndIsDeletedFalse("entry-1")).thenReturn(Optional.of(entry));
    when(glossaryEntryRepository.findByRoadmapIdAndNormalizedTermAndIsDeletedFalse(roadmapId, "search tree"))
        .thenReturn(Optional.empty());
    when(glossaryEntryRepository.save(any(GlossaryEntry.class))).thenAnswer(invocation -> invocation.getArgument(0));
    when(glossaryEntryMapper.toGlossaryEntryResponse(any(GlossaryEntry.class))).thenAnswer(invocation -> {
      GlossaryEntry saved = invocation.getArgument(0);
      return GlossaryEntryResponse.builder()
          .id(saved.getId())
          .roadmapId(saved.getRoadmapId())
          .term(saved.getTerm())
          .definition(saved.getDefinition())
          .createdBy(saved.getCreatedBy())
          .build();
    });

    GlossaryEntryResponse result = roadmapGlossaryService.updateGlossaryEntry(
        roadmapId,
        "entry-1",
        new UpdateGlossaryEntryRequest("Search Tree", "New definition"));

    ArgumentCaptor<GlossaryEntry> captor = ArgumentCaptor.forClass(GlossaryEntry.class);
    verify(glossaryEntryRepository).save(captor.capture());

    assertThat(captor.getValue().getTerm()).isEqualTo("Search Tree");
    assertThat(captor.getValue().getNormalizedTerm()).isEqualTo("search tree");
    assertThat(captor.getValue().getDefinition()).isEqualTo("New definition");
    assertThat(result.getTerm()).isEqualTo("Search Tree");
  }

  @Test
  void deleteGlossaryEntry_marksEntryDeleted() {
    authenticate("teacher-1", "Teacher One", "ROLE_TEACHER");

    String roadmapId = "roadmap-1";
    RoadMap roadmap = RoadMap.builder()
        .ownerId("teacher-1")
        .permissions(List.of())
        .build();
    roadmap.setId(roadmapId);

    GlossaryEntry entry = GlossaryEntry.builder()
        .roadmapId(roadmapId)
        .term("Binary Tree")
        .normalizedTerm("binary tree")
        .definition("Definition")
        .createdBy("teacher-1")
        .build();
    entry.setId("entry-1");

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadmap));
    when(glossaryEntryRepository.findByIdAndIsDeletedFalse("entry-1")).thenReturn(Optional.of(entry));
    when(glossaryEntryRepository.save(any(GlossaryEntry.class))).thenAnswer(invocation -> invocation.getArgument(0));

    roadmapGlossaryService.deleteGlossaryEntry(roadmapId, "entry-1");

    ArgumentCaptor<GlossaryEntry> captor = ArgumentCaptor.forClass(GlossaryEntry.class);
    verify(glossaryEntryRepository).save(captor.capture());
    assertThat(captor.getValue().getIsDeleted()).isTrue();
  }

  @Test
  void getGlossaryEntries_returnsSortedResponses() {
    authenticate("student-1", "Student One", "ROLE_STUDENT");

    String roadmapId = "roadmap-1";
    RoadMap roadmap = RoadMap.builder()
        .ownerId("teacher-1")
        .permissions(List.of(
            RoadMapAccessPermission.builder()
                .userId("student-1")
                .permission(ERoadMapPermission.VIEW)
                .build()))
        .build();
    roadmap.setId(roadmapId);

    GlossaryEntry tree = GlossaryEntry.builder()
        .roadmapId(roadmapId)
        .term("Tree")
        .normalizedTerm("tree")
        .definition("A data structure")
        .createdBy("teacher-1")
        .build();
    tree.setId("entry-2");

    GlossaryEntry array = GlossaryEntry.builder()
        .roadmapId(roadmapId)
        .term("Array")
        .normalizedTerm("array")
        .definition("An ordered collection")
        .createdBy("teacher-1")
        .build();
    array.setId("entry-1");

    when(roadMapRepository.findByIdAndIsDeletedFalse(roadmapId)).thenReturn(Optional.of(roadmap));
    when(glossaryEntryRepository.findByRoadmapIdAndIsDeletedFalseOrderByNormalizedTermAscCreatedDateAsc(roadmapId))
        .thenReturn(List.of(array, tree));
    when(glossaryEntryMapper.toGlossaryEntryResponse(array)).thenReturn(
        GlossaryEntryResponse.builder().id("entry-1").term("Array").build());
    when(glossaryEntryMapper.toGlossaryEntryResponse(tree)).thenReturn(
        GlossaryEntryResponse.builder().id("entry-2").term("Tree").build());

    List<GlossaryEntryResponse> result = roadmapGlossaryService.getGlossaryEntries(roadmapId);

    assertThat(result).extracting(GlossaryEntryResponse::getTerm).containsExactly("Array", "Tree");
  }

  private void authenticate(String userId, String name, String role) {
    Jwt jwt = Jwt.withTokenValue("token")
        .header("alg", "none")
        .subject(userId)
        .claim("name", name)
        .build();

    JwtAuthenticationToken authentication = new JwtAuthenticationToken(
        jwt,
        List.of(new SimpleGrantedAuthority(role)));

    SecurityContextHolder.getContext().setAuthentication(authentication);
  }
}
