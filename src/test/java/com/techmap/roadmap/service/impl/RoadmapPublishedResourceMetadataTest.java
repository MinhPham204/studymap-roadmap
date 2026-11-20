package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.entity.RoadmapPublishEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RoadmapPublishedResourceMetadataTest {
    @Test
    void recordsNewStableResourcesWithoutReclassifyingMovedOrEditedResources() {
        var before = List.of(node("original", "kept", "removed"));
        var after = List.of(node("updated", "kept", "new"));
        var changes = new ArrayList<RoadmapPublishEvent.Change>();

        RoadmapVersionService.appendNewResources(changes, before, after);
        assertThat(changes).singleElement().satisfies(change -> {
            assertThat(change.getType()).isEqualTo("RESOURCE_PUBLISHED");
            assertThat(change.getLogicalId()).isEqualTo("updated");
            assertThat(change.getAssetIdAfter()).isEqualTo("new");
        });

        changes.clear();
        RoadmapVersionService.appendNewResources(changes, after, after);
        assertThat(changes).isEmpty();
    }

    @Test
    void retryOfCommittedPublishReturnsTheExistingResourceEvidenceWithoutWritingAgain() {
        var mongo = org.mockito.Mockito.mock(org.springframework.data.mongodb.core.MongoTemplate.class);
        var redis = org.mockito.Mockito.mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        var service = new RoadmapVersionService(mongo, redis, new com.fasterxml.jackson.databind.ObjectMapper());
        var change = RoadmapPublishEvent.Change.builder()
                .type("RESOURCE_PUBLISHED").logicalId("topic").assetIdAfter("resource").build();
        org.mockito.Mockito.when(mongo.findById(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(RoadmapPublishEvent.class)))
                .thenReturn(RoadmapPublishEvent.builder().changes(List.of(change)).build());
        org.mockito.Mockito.when(mongo.findById("roadmap", com.techmap.roadmap.entity.RoadmapPublishedCurrent.class))
                .thenReturn(com.techmap.roadmap.entity.RoadmapPublishedCurrent.builder()
                        .roadmapId("roadmap").publishEventId("published").lastPublishChanges(List.of(change)).build());

        assertThat(service.publishCurrent("roadmap", "request", "teacher").lastPublishChanges())
                .containsExactly(change);
        org.mockito.Mockito.verify(mongo).findById(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.eq(RoadmapPublishEvent.class));
        org.mockito.Mockito.verify(mongo).findById("roadmap", com.techmap.roadmap.entity.RoadmapPublishedCurrent.class);
        org.mockito.Mockito.verifyNoMoreInteractions(mongo);
        org.mockito.Mockito.verifyNoInteractions(redis);
    }

    private Node node(String id, String... resourceIds) {
        return Node.builder().nodeId(id).resources(java.util.Arrays.stream(resourceIds)
                .map(resourceId -> ResourceNode.builder().resourceId(resourceId).build()).toList()).build();
    }
}
