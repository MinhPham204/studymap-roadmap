package com.techmap.roadmap.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.entity.RoadmapPublishedVersion;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RoadmapPublishedSummaryTest {
    @Test
    void legacyFlashcardsUseTheirPublishedSnapshotAndAreNotResurrectedAfterNewPublish() {
        var mongo = mock(MongoTemplate.class);
        var service = new RoadmapVersionService(mongo, mock(StringRedisTemplate.class), new ObjectMapper());
        var snapshot = new com.techmap.roadmap.entity.LegacyClassPublishedSnapshot();
        snapshot.setFlashcards(List.of(com.techmap.learning.entity.FlashcardSet.builder().title("Frozen cards").build()));
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.LegacyClassPublishedSnapshot.class)))
                .thenReturn(List.of(snapshot));
        assertThat(service.getLegacyClassFlashcards("roadmap")).singleElement()
                .satisfies(set -> assertThat(set.getTitle()).isEqualTo("Frozen cards"));
        when(mongo.findById("roadmap", RoadmapPublishedCurrent.class)).thenReturn(new RoadmapPublishedCurrent());
        assertThat(service.getLegacyClassFlashcards("roadmap")).isEmpty();
    }
    @Test
    void readsAnExistingClassPublishedSnapshotWithoutRepublishingOrWritingData() {
        var mongo = mock(MongoTemplate.class);
        var service = new RoadmapVersionService(mongo, mock(StringRedisTemplate.class), new ObjectMapper());
        var snapshot = new com.techmap.roadmap.entity.LegacyClassPublishedSnapshot();
        snapshot.setRoadmapId("assigned"); snapshot.setName("Already assigned course");
        snapshot.setPublishedAt(java.time.Instant.parse("2026-10-29T00:00:00Z"));
        snapshot.setNodes(List.of(com.techmap.roadmap.entity.Node.builder().nodeId("published-node").build()));
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.LegacyClassPublishedSnapshot.class)))
                .thenReturn(List.of(snapshot));

        assertThat(service.getCurrent("assigned").nodes()).extracting(com.techmap.roadmap.entity.Node::getNodeId)
                .containsExactly("published-node");
        assertThat(service.getCurrentSummaries(List.of("assigned")).get("assigned").name()).isEqualTo("Already assigned course");
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo, times(2)).find(query.capture(), eq(com.techmap.roadmap.entity.LegacyClassPublishedSnapshot.class));
        assertThat(query.getAllValues()).allSatisfy(q -> assertThat(q.getQueryObject().toJson())
                .contains("assigned", "com.techmap.classes.PublishedVersion", "publishedAt"));
        verify(mongo, never()).save(any());
        verify(mongo, never()).insert(any(Object.class));
    }

    @Test
    void refusesToGuessBetweenSeveralUnversionedClassSnapshots() {
        var mongo = mock(MongoTemplate.class);
        var service = new RoadmapVersionService(mongo, mock(StringRedisTemplate.class), new ObjectMapper());
        var first = new com.techmap.roadmap.entity.LegacyClassPublishedSnapshot(); first.setRoadmapId("assigned");
        var second = new com.techmap.roadmap.entity.LegacyClassPublishedSnapshot(); second.setRoadmapId("assigned");
        when(mongo.find(any(Query.class), eq(com.techmap.roadmap.entity.LegacyClassPublishedSnapshot.class)))
                .thenReturn(List.of(first, second));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.getCurrent("assigned"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        assertThat(service.getCurrentSummaries(List.of("assigned"))).isEmpty();
    }
    @Test
    void currentWinsAndLatestLegacyPublishedIsUsedOnlyForRoadmapsWithoutCurrent() {
        var mongo = mock(MongoTemplate.class);
        var service = new RoadmapVersionService(mongo, mock(StringRedisTemplate.class), new ObjectMapper());
        when(mongo.find(any(Query.class), eq(RoadmapPublishedCurrent.class))).thenReturn(List.of(
                RoadmapPublishedCurrent.builder().roadmapId("current").name("Current Published").build()));
        var latest = new RoadmapPublishedVersion();
        latest.setRoadmapId("legacy"); latest.setName("Latest legacy Published");
        var older = new RoadmapPublishedVersion();
        older.setRoadmapId("legacy"); older.setName("Older legacy Published");
        when(mongo.find(any(Query.class), eq(RoadmapPublishedVersion.class))).thenReturn(List.of(latest, older));

        var summaries = service.getCurrentSummaries(List.of("current", "legacy", "unpublished"));

        assertThat(summaries).containsOnlyKeys("current", "legacy");
        assertThat(summaries.get("current").name()).isEqualTo("Current Published");
        assertThat(summaries.get("legacy").name()).isEqualTo("Latest legacy Published");
        var query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(RoadmapPublishedVersion.class));
        assertThat(query.getValue().getQueryObject().toJson()).contains("legacy", "unpublished").doesNotContain("current");
        assertThat(query.getValue().getSortObject().get("versionNumber")).isEqualTo(-1);
        assertThat(query.getValue().getFieldsObject()).doesNotContainKeys("nodes", "edges", "attachments");
    }
}
