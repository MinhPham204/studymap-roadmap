package com.techmap.learning.service;

import com.techmap.classes.ClassActivityPlacement;
import com.techmap.learning.entity.Quiz;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapDraft;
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
    void allowsUnreferencedQuizToBeSavedInPlace() {
        when(mongo.exists(any(Query.class), eq(RoadmapDraft.class))).thenReturn(false);
        when(mongo.exists(any(Query.class), eq(RoadmapPublishedCurrent.class))).thenReturn(false);
        when(mongo.exists(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(false);
        when(mongo.findById("quiz-1", Quiz.class)).thenReturn(null);
        assertThat(guard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-1")).isTrue();
    }

    @Test
    void blocksQuizReferencedByDraftPublishedClassOrLegacyFields() {
        when(mongo.exists(any(Query.class), eq(RoadmapDraft.class))).thenReturn(true);
        assertThat(guard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, "draft-quiz")).isFalse();

        when(mongo.exists(any(Query.class), eq(RoadmapDraft.class))).thenReturn(false);
        when(mongo.exists(any(Query.class), eq(RoadmapPublishedCurrent.class))).thenReturn(true);
        assertThat(guard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, "published-quiz")).isFalse();

        when(mongo.exists(any(Query.class), eq(RoadmapPublishedCurrent.class))).thenReturn(false);
        when(mongo.exists(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(true);
        assertThat(guard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, "class-quiz")).isFalse();

        when(mongo.exists(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(false);
        when(mongo.findById("legacy-quiz", Quiz.class)).thenReturn(
                Quiz.builder().roadmapId("roadmap-1").build());
        assertThat(guard.isMutable(RoadmapActivityAttachment.AssetType.QUIZ, "legacy-quiz")).isFalse();
    }
}
