package com.techmap.classes;

import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.entity.Question;
import com.techmap.learning.entity.Quiz;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PublishedVersionServiceTest {
    MongoTemplate mongo;
    PublishedVersionService service;
    Quiz quiz;
    FlashcardSet cards;

    @BeforeEach void setup() {
        mongo = mock(MongoTemplate.class);
        var conversions = new MongoCustomConversions(List.of());
        var context = new MongoMappingContext();
        context.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        var converter = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, context);
        converter.setCustomConversions(conversions);
        converter.afterPropertiesSet();
        when(mongo.getConverter()).thenReturn(converter);
        when(mongo.insert(any(PublishedVersion.class))).thenAnswer(call -> call.getArgument(0));
        var roadmap = RoadMap.builder().ownerId("teacher").name("Roadmap")
                .nodes(List.of(Node.builder().nodeId("n1").build())).build();
        roadmap.setId("roadmap");
        when(mongo.findById("roadmap", RoadMap.class)).thenReturn(roadmap);
        quiz = Quiz.builder().roadmapId("roadmap").teacherId("teacher")
                .questions(List.of(Question.builder().questionText("Question").build())).build();
        quiz.setId("quiz");
        cards = FlashcardSet.builder().roadmapId("roadmap").teacherId("teacher")
                .cards(List.of(FlashcardSet.Card.builder().id("card").frontContent("Front").backContent("Back").build())).build();
        cards.setId("cards");
        when(mongo.findById("quiz", Quiz.class)).thenReturn(quiz);
        when(mongo.findById("cards", FlashcardSet.class)).thenReturn(cards);
        service = new PublishedVersionService(mongo);
    }

    private AllocationDtos.PublishRequest request() {
        return new AllocationDtos.PublishRequest(List.of("quiz"), List.of("cards"), List.of(), true);
    }

    @Test void publishesRoadmapLevelContentWithoutInventingNodeAssignments() {
        cards.setNodeId("");
        var result = service.publish("roadmap", request(), "teacher");
        assertThat(result.contents()).hasSize(2);
        assertThat(result.contents()).allSatisfy(c -> assertThat(c.nodeId()).isNullOrEmpty());
        assertThat(quiz.getNodeId()).isNull();
        assertThat(cards.getNodeId()).isEmpty();
        verify(mongo).insert(any(PublishedVersion.class));
        verify(mongo, never()).save(any(Quiz.class));
        verify(mongo, never()).save(any(FlashcardSet.class));
    }

    @Test void rejectsAnExplicitNodeOutsideTheRoadmap() {
        quiz.setNodeId("other-roadmap-node");
        assertThatThrownBy(() -> service.publish("roadmap", request(), "teacher")).isInstanceOf(AppException.class);
        verify(mongo, never()).insert(any(PublishedVersion.class));
    }

    @Test void stillRejectsEmptyQuizAndForeignContent() {
        quiz.setQuestions(List.of());
        assertThatThrownBy(() -> service.publish("roadmap", request(), "teacher")).isInstanceOf(AppException.class);
        quiz.setTeacherId("other-teacher");
        assertThatThrownBy(() -> service.publish("roadmap", request(), "teacher")).isInstanceOf(AppException.class);
        verify(mongo, never()).insert(any(PublishedVersion.class));
    }
}
