package com.techmap.roadmap.service.impl;

import com.mongodb.client.MongoClients;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.techmap.roadmap.dto.request.roadmap.CreateRoadMapRequest;
import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.event.RoadmapStreamEvent;
import com.techmap.roadmap.mapper.*;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.roadmap.repository.impl.*;
import com.techmap.roadmap.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "INITIAL_CREATE_TEST_MONGO_URI", matches = ".+")
class InitialRoadmapTransactionIntegrationTest {
    @Test void commitsAllOrRollsBackAndOnlyNotifiesAfterCommit() {
        String database = "initial_create_" + UUID.randomUUID().toString().replace("-", "");
        try (var client = MongoClients.create(System.getenv("INITIAL_CREATE_TEST_MONGO_URI"))) {
            var factory = new SimpleMongoClientDatabaseFactory(client, database);
            var mongo = spy(new MongoTemplate(factory));
            var manager = new MongoTransactionManager(factory);
            var repo = mock(RoadMapRepository.class);
            var categories = mock(RoadmapCategoryRepository.class);
            var mapper = mock(RoadmapMapper.class);
            var payments = mock(PaymentRestClient.class);
            var notifications = mock(NotificationStreamPublisher.class);
            var category = mongo.save(RoadmapCategory.builder().name("Test category").description("Test").build());
            when(categories.findByIdAndIsDeletedFalse(anyString())).thenReturn(Optional.of(category));
            when(mapper.toRoadMap(any())).thenAnswer(i -> RoadMap.builder().name("Example").description("Example description").build());
            when(payments.getPlanLimits()).thenReturn(new PlanLimitsResponse(-1, -1));
            when(repo.save(any(RoadMap.class))).thenAnswer(i -> mongo.save(i.getArgument(0)));
            var service = new RoadmapService(repo, categories, mapper,
                    mock(RoadmapVersionService.class), mock(RoadmapUserNodeStatusRepository.class),
                    mock(ReactionRepository.class), notifications,
                    mock(StorageRestClient.class), payments, mongo, mock(RoadmapCatalogEnricher.class), mock(com.techmap.classes.ClassRoadmapAllocationService.class));
            var proxyFactory = new ProxyFactory(service);
            proxyFactory.setProxyTargetClass(true);
            proxyFactory.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
            var transactionalService = (RoadmapService) proxyFactory.getProxy();
            var jwt = Jwt.withTokenValue("test").header("alg", "none").subject("owner").build();
            SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
            var request = CreateRoadMapRequest.builder().name("Example").description("Example description")
                    .roadmapCategoryId(category.getId()).teacherIds(List.of("teacher-2")).studentIds(List.of()).build();
            doAnswer(invocation -> {
                verifyNoInteractions(notifications);
                return invocation.callRealMethod();
            }).when(mongo).insert(any(RoadmapDraft.class));
            var response = transactionalService.create(request);
            assertThat(response).isNotNull();
            var published = mongo.findById(response.getId(), RoadmapPublishedCurrent.class);
            var draft = mongo.findById(response.getId(), RoadmapDraft.class);
            assertThat(mongo.findById(response.getId(), RoadMap.class)).isNotNull();
            assertThat(published).isNotNull();
            assertThat(draft).isNotNull();
            assertThat(published.getCategory().getId()).isEqualTo(category.getId());
            assertThat(draft.getCategory().getId()).isEqualTo(category.getId());
            assertThat(published.getNodes()).isEmpty();
            assertThat(published.getEdges()).isEmpty();
            assertThat(draft.getNodes()).isEmpty();
            assertThat(draft.getEdges()).isEmpty();
            assertThat(draft.getBasePublishEventId()).isEqualTo(published.getPublishEventId());
            verify(notifications, times(1)).publish(any());

            var syncService = new RoadmapDocumentSyncService(mongo, new ObjectMapper(), categories);
            assertThat(syncService.applyDraftSnapshot(RoadmapStreamEvent.builder()
                    .eventType("DRAFT_CHECKPOINT").roadmapId(response.getId())
                    .checkpointId("checkpoint-1").checkpointSequence("1")
                    .publishRequestId("publish-test").nodes("[]").edges("[]")
                    .roadmapInfo("{\"name\":\"Updated Draft\",\"description\":\"Example description\"}")
                    .build())).isTrue();
            assertThat(mongo.findById(response.getId(), RoadmapPublishedCurrent.class).getName())
                    .isEqualTo("Example");
            var versionService = new RoadmapVersionService(mongo, mock(StringRedisTemplate.class), new ObjectMapper());
            assertThat(versionService.getAttachmentConflicts(response.getId())).isEmpty();
            var updated = versionService.publishCurrent(response.getId(), "publish-test", "owner");
            assertThat(updated.name()).isEqualTo("Updated Draft");
            assertThat(updated.publishEventId()).isNotEqualTo(published.getPublishEventId());
            assertThat(mongo.findById(response.getId(), RoadmapDraft.class).getBasePublishEventId())
                    .isEqualTo(updated.publishEventId());

            reset(notifications);
            doThrow(new IllegalStateException("notification unavailable")).when(notifications).publish(any());
            var second = transactionalService.create(request);
            assertThat(mongo.findById(second.getId(), RoadmapPublishedCurrent.class)).isNotNull();
            assertThat(mongo.findById(second.getId(), RoadmapDraft.class)).isNotNull();
            verify(notifications).publish(any());
            doThrow(new IllegalStateException("simulated draft write failure")).when(mongo).insert(any(RoadmapDraft.class));
            assertThatThrownBy(() -> transactionalService.create(request))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(mongo.findAll(RoadMap.class)).hasSize(2);
            assertThat(mongo.findAll(RoadmapPublishedCurrent.class)).hasSize(2);
            assertThat(mongo.findAll(RoadmapDraft.class)).hasSize(2);
            verify(notifications, times(1)).publish(any());
            client.getDatabase(database).drop();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
