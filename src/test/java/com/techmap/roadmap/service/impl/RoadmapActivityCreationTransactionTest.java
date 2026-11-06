package com.techmap.roadmap.service.impl;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.learning.dto.request.CreateQuizRequest;
import com.techmap.learning.dto.response.QuizDetailResponse;
import com.techmap.learning.service.FlashcardService;
import com.techmap.learning.service.IAssignmentService;
import com.techmap.learning.service.QuizService;
import com.techmap.learning.service.QuestionService;
import com.techmap.learning.dto.request.CreateQuestionRequest;
import com.techmap.learning.entity.Quiz;
import com.techmap.roadmap.dto.request.roadmap.CreateAndAttachRoadmapActivityRequest;
import com.techmap.roadmap.entity.RoadmapActivityAttachment;
import com.techmap.shared.exception.AppException;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.util.UUID;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Opt-in live proof that asset creation rolls back when Draft attachment validation fails. */
class RoadmapActivityCreationTransactionTest {
    @Test
    void doesNotLeaveAQuizAssetWhenDraftAttachmentFails() {
        String uri = System.getenv("ROADMAP_MIGRATION_REHEARSAL_URI");
        Assumptions.assumeTrue(uri != null && !uri.isBlank(), "Set ROADMAP_MIGRATION_REHEARSAL_URI to opt in");
        String database = "roadmap_activity_atomic_" + UUID.randomUUID().toString().replace("-", "");
        try (MongoClient client = MongoClients.create(uri)) {
            MongoTemplate mongo = new MongoTemplate(client, database);
            QuizService quizService = mock(QuizService.class);
            QuestionService questionService = mock(QuestionService.class);
            IAssignmentService assignmentService = mock(IAssignmentService.class);
            FlashcardService flashcardService = mock(FlashcardService.class);
            RoadmapDraftService draftService = mock(RoadmapDraftService.class);
            when(quizService.createQuiz(any(CreateQuizRequest.class), anyString())).thenAnswer(invocation -> {
                Quiz asset = Quiz.builder().title("Atomic test quiz").teacherId("teacher-1").visible(false).build();
                asset.setId("quiz-atomic-test");
                mongo.insert(asset);
                return QuizDetailResponse.builder().id(asset.getId()).title(asset.getTitle()).build();
            });
            when(draftService.attachActivity(anyString(), any(), anyString()))
                    .thenThrow(new AppException(com.techmap.shared.exception.ErrorCode.METHOD_ARGUMENT_NOT_VALID));

            RoadmapActivityCreationService target = new RoadmapActivityCreationService(quizService, questionService, assignmentService,
                    flashcardService, draftService, mongo, new com.fasterxml.jackson.databind.ObjectMapper());
            MongoTransactionManager manager = new MongoTransactionManager(mongo.getMongoDatabaseFactory());
            ProxyFactory proxyFactory = new ProxyFactory(target);
            proxyFactory.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
            RoadmapActivityCreationService service = (RoadmapActivityCreationService) proxyFactory.getProxy();
            var request = new CreateAndAttachRoadmapActivityRequest("atomic-test-request", RoadmapActivityAttachment.AssetType.QUIZ,
                    RoadmapActivityAttachment.Scope.NODE, "invalid-node", 0,
                    new CreateQuizRequest("Atomic test quiz", null, "roadmap-1", null, false, null, null, 10, 1),
                    null, null, List.of(new CreateQuestionRequest("Question", com.techmap.learning.enums.QuestionType.SHORT_ANSWER,
                            1, null, null, null, "Answer", List.of())));

            assertThatThrownBy(() -> service.createAndAttach("roadmap-1", request, "teacher-1"))
                    .isInstanceOf(AppException.class);
            assertThat(mongo.count(org.springframework.data.mongodb.core.query.Query.query(
                    org.springframework.data.mongodb.core.query.Criteria.where("_id").is("quiz-atomic-test")), Quiz.class))
                    .isZero();
        } finally {
            try (MongoClient cleanup = MongoClients.create(uri)) {
                cleanup.getDatabase(database).drop();
            }
        }
    }
}
