package com.techmap.classes;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.entity.Quiz;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.QuizService;
import com.techmap.roadmap.dto.response.roadmap.RoadmapPublishedResponse;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Opt-in proof that a failed class placement rolls back the newly created asset. */
class ClassActivityCreationTransactionTest {
    @Test
    void rollsBackQuizAssetWhenClassPlacementFails() {
        String uri = System.getenv("ROADMAP_MIGRATION_REHEARSAL_URI");
        Assumptions.assumeTrue(uri != null && !uri.isBlank(), "Set ROADMAP_MIGRATION_REHEARSAL_URI to opt in");
        String database = "class_activity_atomic_" + UUID.randomUUID().toString().replace("-", "");
        try (MongoClient client = MongoClients.create(uri)) {
            MongoTemplate mongo = new MongoTemplate(client, database);
            QuizService quizzes = mock(QuizService.class);
            IAssignmentService assignments = mock(IAssignmentService.class);
            FlashcardService flashcards = mock(FlashcardService.class);
            ClassActivityPlacementService placements = mock(ClassActivityPlacementService.class);
            ClassRoadmapAllocationService allocations = mock(ClassRoadmapAllocationService.class);
            RoadmapVersionService versions = mock(RoadmapVersionService.class);
            when(allocations.requireTeacherAllocation("allocation-1", "teacher-1")).thenReturn(
                    ClassRoadmapAllocation.builder().id("allocation-1").classId("class-1").roadmapId("roadmap-1").build());
            when(versions.getCurrent("roadmap-1")).thenReturn(RoadmapPublishedResponse.builder()
                    .nodes(List.of(Node.builder().nodeId("node-1").build())).build());
            when(placements.findCreateReplay(anyString(), anyString(), any(), anyString(), anyString(), anyString())).thenReturn(null);
            when(quizzes.createQuiz(any(CreateQuizRequest.class), eq("teacher-1"))).thenAnswer(invocation -> {
                Quiz asset = Quiz.builder().title("Atomic class quiz").teacherId("teacher-1").visible(false).libraryListed(false).build();
                asset.setId("quiz-atomic-class-test");
                mongo.insert(asset);
                return QuizDetailResponse.builder().id(asset.getId()).title(asset.getTitle()).build();
            });
            doThrow(new RuntimeException("placement write failed")).when(placements)
                    .placeCreated(anyString(), anyString(), any(), anyString(), anyString());

            ClassActivityCreationService target = new ClassActivityCreationService(quizzes, assignments, flashcards,
                    placements, allocations, versions);
            MongoTransactionManager manager = new MongoTransactionManager(mongo.getMongoDatabaseFactory());
            ProxyFactory proxyFactory = new ProxyFactory(target);
            proxyFactory.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
            ClassActivityCreationService service = (ClassActivityCreationService) proxyFactory.getProxy();

            assertThatThrownBy(() -> service.createAndPlace("class-1", "allocation-1",
                    new CreateClassActivityRequest("atomic-class-request", RoadmapActivityAttachment.AssetType.QUIZ,
                            "node-1", "Atomic class quiz", null, null, null, null), "teacher-1"))
                    .isInstanceOf(RuntimeException.class);
            assertThat(mongo.count(org.springframework.data.mongodb.core.query.Query.query(
                    org.springframework.data.mongodb.core.query.Criteria.where("_id").is("quiz-atomic-class-test")), Quiz.class)).isZero();
        } finally {
            try (MongoClient cleanup = MongoClients.create(uri)) {
                cleanup.getDatabase(database).drop();
            }
        }
    }
}
