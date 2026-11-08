package com.techmap.roadmap;

import com.techmap.roadmap.entity.ExcelImportJob;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.service.impl.AdminRoadmapMetricsService;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminRoadmapMetricsServiceTest {
    @Test
    void returnsPublicPrivateAndPersistedFailedJobTotals() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.count(any(Query.class), eq(RoadMap.class))).thenReturn(12L, 8L);
        when(mongo.count(any(Query.class), eq(ExcelImportJob.class))).thenReturn(3L);
        var result = new AdminRoadmapMetricsService(mongo).get();
        assertThat(result.publicRoadmaps()).isEqualTo(12);
        assertThat(result.privateRoadmaps()).isEqualTo(8);
        assertThat(result.failedBackgroundJobs()).isEqualTo(3);
        assertThat(result.asOf()).isNotNull();
    }
}
