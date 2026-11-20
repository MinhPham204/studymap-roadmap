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
        Quiz quiz = Quiz.builder().visible(false).build();
        FlashcardSet cards = FlashcardSet.builder().visible(false).build();
        Assignment assignment = Assignment.builder().visible(false).build();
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
}
