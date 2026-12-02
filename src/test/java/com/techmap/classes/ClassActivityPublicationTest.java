package com.techmap.classes;

import com.techmap.learning.entity.*;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.entity.RoadmapActivityAttachment.AssetType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ClassActivityPublicationTest {
    @ParameterizedTest @EnumSource(AssetType.class)
    void draftIsRejectedUntilPublishedAndDeletedAssetsStayUnavailable(AssetType type) {
        MongoTemplate mongo = mock(MongoTemplate.class);
        Quiz quiz = Quiz.builder().visible(false).libraryListed(false).build();
        FlashcardSet cards = FlashcardSet.builder().visible(false).libraryListed(false).build();
        Assignment assignment = Assignment.builder().visible(false).libraryListed(false).build();
        when(mongo.findById("asset", Quiz.class)).thenReturn(quiz);
        when(mongo.findById("asset", FlashcardSet.class)).thenReturn(cards);
        when(mongo.findById("asset", Assignment.class)).thenReturn(assignment);
        var empty = RoadmapPublishedResponse.builder().roadmapId("roadmap").attachments(List.of()).build();
        assertThat(ClassActivityPublication.isPublished(mongo, empty, type, "asset")).isFalse();
        var attached = RoadmapPublishedResponse.builder().roadmapId("roadmap").attachments(List.of(
                RoadmapActivityAttachment.builder().assetType(type).assetId("asset").build())).build();
        assertThat(ClassActivityPublication.isPublished(mongo, attached, type, "asset")).isTrue();
        quiz.setVisible(true); cards.setVisible(true); assignment.setVisible(true);
        assertThat(ClassActivityPublication.isPublished(mongo, empty, type, "asset")).isTrue();
        quiz.setDeleted(true); cards.setDeleted(true); assignment.setIsDeleted(true);
        assertThat(ClassActivityPublication.isPublished(mongo, attached, type, "asset")).isFalse();
        assertThat(ClassActivityPublication.isPublished(mongo, empty, type, "missing")).isFalse();
    }

    @ParameterizedTest @EnumSource(AssetType.class)
    void explicitlyListedPrivateAssetsAreAvailableWithinTheirClass(AssetType type) {
        MongoTemplate mongo = mock(MongoTemplate.class);
        Quiz quiz = Quiz.builder().visible(false).libraryListed(true).build();
        FlashcardSet cards = FlashcardSet.builder().visible(false).libraryListed(true).build();
        Assignment assignment = Assignment.builder().visible(false).libraryListed(true).build();
        when(mongo.findById("asset", Quiz.class)).thenReturn(quiz);
        when(mongo.findById("asset", FlashcardSet.class)).thenReturn(cards);
        when(mongo.findById("asset", Assignment.class)).thenReturn(assignment);
        var empty = RoadmapPublishedResponse.builder().roadmapId("roadmap").attachments(List.of()).build();

        assertThat(ClassActivityPublication.isPublished(mongo, empty, type, "asset")).isTrue();
    }

    @ParameterizedTest @EnumSource(AssetType.class)
    void legacyLibraryAssetsWithoutAListedFlagRemainAvailable(AssetType type) {
        MongoTemplate mongo = mock(MongoTemplate.class);
        Quiz quiz = Quiz.builder().visible(false).build();
        FlashcardSet cards = FlashcardSet.builder().visible(false).build();
        Assignment assignment = Assignment.builder().visible(false).build();
        when(mongo.findById("asset", Quiz.class)).thenReturn(quiz);
        when(mongo.findById("asset", FlashcardSet.class)).thenReturn(cards);
        when(mongo.findById("asset", Assignment.class)).thenReturn(assignment);
        var empty = RoadmapPublishedResponse.builder().roadmapId("roadmap").attachments(List.of()).build();

        assertThat(ClassActivityPublication.isPublished(mongo, empty, type, "asset")).isTrue();
    }

    @ParameterizedTest @EnumSource(AssetType.class)
    void privateCopiedAssetsAreUsableWhenPlacedInAnAllocation(AssetType type) {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.findById("asset", Quiz.class)).thenReturn(Quiz.builder().visible(false).libraryListed(false).build());
        when(mongo.findById("asset", FlashcardSet.class)).thenReturn(FlashcardSet.builder().visible(false).libraryListed(false).build());
        when(mongo.findById("asset", Assignment.class)).thenReturn(Assignment.builder().visible(false).libraryListed(false).build());

        assertThat(ClassActivityPublication.isUsableInAllocation(mongo, type, "asset")).isTrue();
    }

    @ParameterizedTest @EnumSource(AssetType.class)
    void deletedOrMissingAssetsCannotBeUsedEvenWithAnAllocationPlacement(AssetType type) {
        MongoTemplate mongo = mock(MongoTemplate.class);
        Quiz quiz = Quiz.builder().build(); quiz.setDeleted(true);
        FlashcardSet cards = FlashcardSet.builder().build(); cards.setDeleted(true);
        Assignment assignment = Assignment.builder().build(); assignment.setIsDeleted(true);
        when(mongo.findById("deleted", Quiz.class)).thenReturn(quiz);
        when(mongo.findById("deleted", FlashcardSet.class)).thenReturn(cards);
        when(mongo.findById("deleted", Assignment.class)).thenReturn(assignment);

        assertThat(ClassActivityPublication.isUsableInAllocation(mongo, type, "deleted")).isFalse();
        assertThat(ClassActivityPublication.isUsableInAllocation(mongo, type, "missing")).isFalse();
    }
}
