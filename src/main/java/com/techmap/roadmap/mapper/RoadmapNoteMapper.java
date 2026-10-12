package com.techmap.roadmap.mapper;

import com.techmap.roadmap.dto.request.roadmapnote.CreateRoadmapNoteRequest;
import com.techmap.roadmap.dto.request.roadmapnote.UpdateRoadmapNoteRequest;
import com.techmap.roadmap.dto.response.roadmapnote.RoadmapNoteResponse;
import com.techmap.roadmap.entity.RoadmapNote;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

@Mapper(componentModel = "spring")
public interface RoadmapNoteMapper {

  /**
   * Convert RoadmapNote entity to RoadmapNoteResponse DTO
   */
  RoadmapNoteResponse toRoadmapNoteResponse(RoadmapNote roadmapNote);

  /**
   * Convert CreateRoadmapNoteRequest to RoadmapNote entity
   * Note: id, createdDate, updatedDate, isDeleted are not set and should be
   * handled by service
   */
  @Mapping(target = "id", ignore = true)
  @Mapping(target = "createdDate", ignore = true)
  @Mapping(target = "updatedDate", ignore = true)
  @Mapping(target = "isDeleted", ignore = true)
  @Mapping(target = "roadmapId", ignore = true)
  @Mapping(target = "userId", ignore = true)
  RoadmapNote toRoadmapNote(CreateRoadmapNoteRequest request);

  /**
   * Update existing RoadmapNote entity with data from UpdateRoadmapNoteRequest
   * Note: only content field is updated; id, roadmapId, userId, timestamps remain
   * unchanged
   */
  @Mapping(target = "id", ignore = true)
  @Mapping(target = "createdDate", ignore = true)
  @Mapping(target = "updatedDate", ignore = true)
  @Mapping(target = "isDeleted", ignore = true)
  @Mapping(target = "roadmapId", ignore = true)
  @Mapping(target = "userId", ignore = true)
  void updateRoadmapNoteFromRequest(UpdateRoadmapNoteRequest request, @MappingTarget RoadmapNote roadmapNote);
}
