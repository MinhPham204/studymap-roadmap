package com.techmap.roadmap.service;

import com.techmap.roadmap.dto.request.glossary.CreateGlossaryEntryRequest;
import com.techmap.roadmap.dto.request.glossary.UpdateGlossaryEntryRequest;
import com.techmap.roadmap.dto.response.glossary.GlossaryEntryResponse;

import java.util.List;

public interface IRoadmapGlossaryService {

  GlossaryEntryResponse createGlossaryEntry(String roadmapId, CreateGlossaryEntryRequest request);

  GlossaryEntryResponse updateGlossaryEntry(String roadmapId, String entryId, UpdateGlossaryEntryRequest request);

  void deleteGlossaryEntry(String roadmapId, String entryId);

  List<GlossaryEntryResponse> getGlossaryEntries(String roadmapId);
}
