package com.techmap.learning.service;

import com.techmap.classes.ClassActivityPlacement;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RoadmapAssetMutationGuardTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final RoadmapAssetMutationGuard guard = new RoadmapAssetMutationGuard(mongo);

    @Test
    void locksAssetsUsedByPublishedRoadmapOrActiveClassPlacement() {
        when(mongo.exists(any(Query.class), eq(RoadmapPublishedCurrent.class))).thenReturn(true, false);
        when(mongo.exists(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(false, true);

        assertThat(guard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-1")).isFalse();
        assertThat(guard.isMutable(RoadmapActivityAttachment.AssetType.ASSIGNMENT, "assignment-1")).isFalse();
    }

    @Test
    void leavesUnusedAssetsEditable() {
        when(mongo.exists(any(Query.class), eq(RoadmapPublishedCurrent.class))).thenReturn(false);
        when(mongo.exists(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(false);

        assertThat(guard.isMutable(RoadmapActivityAttachment.AssetType.FLASHCARD, "flashcard-1")).isTrue();
    }
}
