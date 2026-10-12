package com.techmap.roadmap.mapper;

import com.techmap.roadmap.dto.request.glossary.CreateGlossaryEntryRequest;
import com.techmap.roadmap.dto.request.glossary.UpdateGlossaryEntryRequest;
import com.techmap.roadmap.dto.response.glossary.GlossaryEntryResponse;
import com.techmap.roadmap.entity.GlossaryEntry;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

@Mapper(componentModel = "spring")
public interface GlossaryEntryMapper {

  GlossaryEntryResponse toGlossaryEntryResponse(GlossaryEntry glossaryEntry);

  @Mapping(target = "roadmapId", ignore = true)
  @Mapping(target = "normalizedTerm", ignore = true)
  @Mapping(target = "createdBy", ignore = true)
  GlossaryEntry toGlossaryEntry(CreateGlossaryEntryRequest request);

  @Mapping(target = "id", ignore = true)
  @Mapping(target = "createdDate", ignore = true)
  @Mapping(target = "updatedDate", ignore = true)
  @Mapping(target = "isDeleted", ignore = true)
  @Mapping(target = "roadmapId", ignore = true)
  @Mapping(target = "normalizedTerm", ignore = true)
  @Mapping(target = "createdBy", ignore = true)
  void updateGlossaryEntryFromRequest(UpdateGlossaryEntryRequest request, @MappingTarget GlossaryEntry glossaryEntry);
}
