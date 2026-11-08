package com.techmap.roadmap.repository.impl;

import com.techmap.roadmap.entity.ExcelImportJob;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import com.techmap.roadmap.enums.EImportJobStatus;

@Repository
public interface ExcelImportJobRepository extends MongoRepository<ExcelImportJob, String> {

    Page<ExcelImportJob> findAllByRoadmapIdOrderByCreatedAtDesc(String roadmapId, Pageable pageable);

    Optional<ExcelImportJob> findByIdAndRequestedBy(String id, String requestedBy);

    Optional<ExcelImportJob> findByIdAndRoadmapId(String id, String roadmapId);

    Page<ExcelImportJob> findByStatusOrderByCreatedAtDesc(EImportJobStatus status, Pageable pageable);
}
