package com.techmap.learning.service;

import com.techmap.classes.ClassActivityPlacement;
import com.techmap.classes.ClassRoadmapAllocation;
import com.techmap.classes.ClassRoadmapAllocationService;
import com.techmap.learning.entity.Quiz;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoadmapAssetUsageServiceTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
    private final RoadmapAssetUsageService service = new RoadmapAssetUsageService(mongo, allocations);

    @Test
    void listsDraftPublishedAndClassUseWithAllocationIdentity() {
        when(mongo.findById("quiz-1", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        var attachment = RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                .scope(RoadmapActivityAttachment.Scope.NODE).nodeId("node-1")
                .assetType(RoadmapActivityAttachment.AssetType.QUIZ).assetId("quiz-1").build();
        RoadmapDraft draft = RoadmapDraft.builder().roadmapId("roadmap-1").attachments(List.of(attachment)).build();
        RoadmapPublishedCurrent published = RoadmapPublishedCurrent.builder().roadmapId("roadmap-1").name("Map")
                .attachments(List.of(attachment)).build();
        when(mongo.find(any(Query.class), any(Class.class))).thenAnswer(invocation -> {
            Class<?> collectionType = invocation.getArgument(1);
            if (collectionType == RoadmapDraft.class) return List.of(draft);
            if (collectionType == RoadmapPublishedCurrent.class) return List.of(published);
            if (collectionType == ClassRoadmapAllocation.class) return List.of(
                    ClassRoadmapAllocation.builder().id("allocation-1").roadmapId("roadmap-1").build());
            return List.of();
        });
        RoadMap ownedRoadmap = RoadMap.builder().name("Map").ownerId("teacher-1").build();
        ownedRoadmap.setId("roadmap-1");
        when(mongo.findById("roadmap-1", RoadMap.class)).thenReturn(ownedRoadmap);

        var usages = service.list(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-1", "teacher-1");

        assertThat(usages).extracting(RoadmapAssetUsageService.AssetUsage::state)
                .containsExactly("DRAFT", "PUBLISHED", "ALLOCATION_SHARED");
        assertThat(usages.get(2).allocationId()).isEqualTo("allocation-1");
    }

    @Test
    void doesNotExposeAssetUsageToNonOwner() {
        when(mongo.findById("quiz-1", Quiz.class)).thenReturn(Quiz.builder().teacherId("other-teacher").build());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.list(
                RoadmapActivityAttachment.AssetType.QUIZ, "quiz-1", "teacher-1"))
                .isInstanceOf(com.techmap.shared.exception.AppException.class);
        verify(mongo, org.mockito.Mockito.never()).find(any(Query.class), eq(RoadmapDraft.class));
    }

    @Test
    void reportsWhenAllocationHasReplacedTheSharedActivityWithItsOwnOverride() {
        when(mongo.findById("quiz-1", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        var attachment = RoadmapActivityAttachment.builder().logicalActivityId("activity-1")
                .scope(RoadmapActivityAttachment.Scope.ROADMAP).assetType(RoadmapActivityAttachment.AssetType.QUIZ)
                .assetId("quiz-1").build();
        RoadmapPublishedCurrent published = RoadmapPublishedCurrent.builder().roadmapId("roadmap-1").name("Map")
                .attachments(List.of(attachment)).build();
        when(mongo.find(any(Query.class), any(Class.class))).thenAnswer(invocation -> {
            Class<?> type = invocation.getArgument(1);
            if (type == RoadmapPublishedCurrent.class) return List.of(published);
            if (type == ClassRoadmapAllocation.class) return List.of(ClassRoadmapAllocation.builder()
                    .id("allocation-1").roadmapId("roadmap-1").classId("class-1").build());
            return List.of();
        });
        RoadMap ownedRoadmap = RoadMap.builder().name("Map").ownerId("teacher-1").build(); ownedRoadmap.setId("roadmap-1");
        when(mongo.findById("roadmap-1", RoadMap.class)).thenReturn(ownedRoadmap);
        when(mongo.findOne(any(Query.class), eq(ClassActivityPlacement.class))).thenReturn(
                ClassActivityPlacement.builder().id("override-1").logicalActivityId("activity-1")
                        .allocationId("allocation-1").overridesSharedActivity(true).assetId("quiz-copy").active(true).build());

        var usages = service.list(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-1", "teacher-1");

        assertThat(usages).extracting(RoadmapAssetUsageService.AssetUsage::state).containsExactly("PUBLISHED", "ALLOCATION_OVERRIDDEN");
        assertThat(usages.get(1).allocationId()).isEqualTo("allocation-1");
    }

    @Test
    void readsLegacyRoadmapAttachmentByItsStoredIdentityWithoutMutatingIt() {
        when(mongo.findById("quiz-legacy", Quiz.class)).thenReturn(Quiz.builder().teacherId("teacher-1").build());
        var legacy = RoadmapActivityAttachment.builder().logicalActivityId("legacy-activity-id")
                .scope(RoadmapActivityAttachment.Scope.ROADMAP).assetType(RoadmapActivityAttachment.AssetType.QUIZ)
                .assetId("quiz-legacy").position(4).build();
        var published = RoadmapPublishedCurrent.builder().roadmapId("roadmap-1").name("Old roadmap")
                .attachments(List.of(legacy)).build();
        when(mongo.find(any(Query.class), any(Class.class))).thenAnswer(invocation -> {
            Class<?> type = invocation.getArgument(1);
            if (type == RoadmapPublishedCurrent.class) return List.of(published);
            return List.of();
        });
        RoadMap roadmap = RoadMap.builder().name("Old roadmap").ownerId("teacher-1").build();
        roadmap.setId("roadmap-1");
        when(mongo.findById("roadmap-1", RoadMap.class)).thenReturn(roadmap);

        var usage = service.list(RoadmapActivityAttachment.AssetType.QUIZ, "quiz-legacy", "teacher-1").getFirst();

        assertThat(usage.logicalActivityId()).isEqualTo("legacy-activity-id");
        assertThat(usage.scope()).isEqualTo("ROADMAP");
        assertThat(usage.nodeId()).isNull();
        verify(mongo, never()).save(any());
        verify(mongo, never()).updateFirst(any(Query.class), any(), any(Class.class));
    }
}
