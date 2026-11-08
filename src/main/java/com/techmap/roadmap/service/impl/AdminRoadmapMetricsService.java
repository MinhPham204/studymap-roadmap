package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.entity.ExcelImportJob;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class AdminRoadmapMetricsService {
    private final MongoTemplate mongoTemplate;

    public record Metrics(long publicRoadmaps, long privateRoadmaps, long failedBackgroundJobs,
                          Instant asOf, String status) {}

    public Metrics get() {
        Criteria active = Criteria.where("is_deleted").ne(true);
        long publicCount = mongoTemplate.count(Query.query(new Criteria().andOperator(active,
                Criteria.where("scope").is(EAccessStatusRoadmap.PUBLIC))), RoadMap.class);
        long privateCount = mongoTemplate.count(Query.query(new Criteria().andOperator(active,
                Criteria.where("scope").ne(EAccessStatusRoadmap.PUBLIC))), RoadMap.class);
        long failedJobs = mongoTemplate.count(Query.query(Criteria.where("status").is("FAILED")), ExcelImportJob.class);
        return new Metrics(publicCount, privateCount, failedJobs, Instant.now(), "AVAILABLE");
    }
}
