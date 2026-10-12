package com.techmap.roadmap.repository.impl;

import com.techmap.roadmap.entity.GlossaryEntry;
import com.techmap.roadmap.repository.BaseRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface GlossaryEntryRepository extends BaseRepository<GlossaryEntry, String> {

  Optional<GlossaryEntry> findByIdAndIsDeletedFalse(String id);

  Optional<GlossaryEntry> findByRoadmapIdAndNormalizedTermAndIsDeletedFalse(String roadmapId, String normalizedTerm);

  List<GlossaryEntry> findByRoadmapIdAndIsDeletedFalseOrderByNormalizedTermAscCreatedDateAsc(String roadmapId);
}
