package com.techmap.roadmap.service.impl;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.roadmap.dto.request.roadmap.AIEdgeImportRequest;
import com.techmap.roadmap.dto.request.roadmap.AIGeneratedRoadmapImportRequest;
import com.techmap.roadmap.dto.request.roadmap.AINodeImportRequest;
import com.techmap.roadmap.dto.response.payment.PlanLimitsResponse;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadmapDraft;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.mapper.RoadmapMapper;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.roadmap.repository.impl.ReactionRepository;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import com.techmap.roadmap.service.PaymentRestClient;
import com.techmap.roadmap.service.StorageRestClient;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoadmapAiImportTransactionTest {
    private static final String OWNER_ID = "teacher-ai-import";
    private static final String PERIOD_ID = "period-ai-import";

    private static MongoDBContainer mongoContainer;
    private static MongoClient externalMongoClient;
    private static SimpleMongoClientDatabaseFactory databaseFactory;
    private static MongoTemplate mongo;

    @BeforeAll
    static void startMongoReplicaSet() {
        String testMongoUri = System.getenv("ROADMAP_AI_IMPORT_TEST_MONGODB_URI");
        if (testMongoUri != null && !testMongoUri.isBlank()) {
            externalMongoClient = MongoClients.create(testMongoUri);
            databaseFactory = new SimpleMongoClientDatabaseFactory(externalMongoClient,
                    "roadmap_ai_import_test_" + UUID.randomUUID().toString().replace("-", ""));
        } else {
            assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
                    "Set ROADMAP_AI_IMPORT_TEST_MONGODB_URI to an isolated replica set or enable Docker");
            mongoContainer = new MongoDBContainer(DockerImageName.parse("mongo:7"));
            mongoContainer.start();
            databaseFactory = new SimpleMongoClientDatabaseFactory(
                    mongoContainer.getReplicaSetUrl("roadmap_ai_import_txn_test"));
        }
        mongo = new MongoTemplate(databaseFactory);
    }

    @AfterAll
    static void stopMongoReplicaSet() throws Exception {
        if (mongo != null) mongo.getDb().drop();
        if (databaseFactory != null) databaseFactory.destroy();
        if (externalMongoClient != null) externalMongoClient.close();
        if (mongoContainer != null) mongoContainer.stop();
    }

    @BeforeEach
    void setAuthentication() {
        var jwt = Jwt.withTokenValue("test-token").header("alg", "none").subject(OWNER_ID).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createsReadablePublishedAndDraftSnapshotsAndCommitsQuota() {
        String roadmapId = newRoadmapId();
        PaymentRestClient payment = configuredPaymentClient();
        RoadMapRepository roadmaps = repositoryPersistingToMongo(roadmapId);
        RoadmapService service = transactionalService(roadmaps, payment);

        var response = service.createFromAiGenerated(aiRequest());

        assertThat(response.getId()).isEqualTo(roadmapId);
        RoadMap storedRoadmap = mongo.findById(roadmapId, RoadMap.class);
        RoadmapPublishedCurrent published = mongo.findById(roadmapId, RoadmapPublishedCurrent.class);
        RoadmapDraft draft = mongo.findById(roadmapId, RoadmapDraft.class);

        assertThat(storedRoadmap).isNotNull();
        assertThat(storedRoadmap.getScope()).isEqualTo(EAccessStatusRoadmap.GROUP);
        assertThat(published).isNotNull();
        assertThat(draft).isNotNull();
        assertThat(published.getName()).isEqualTo(storedRoadmap.getName());
        assertThat(draft.getName()).isEqualTo(storedRoadmap.getName());
        assertThat(published.getNodes()).extracting(Node::getNodeId).containsExactly("node-1", "node-2");
        assertThat(draft.getNodes()).extracting(Node::getNodeId).containsExactly("node-1", "node-2");
        assertThat(published.getEdges()).extracting(Edge::getEdgeId).containsExactly("edge-1");
        assertThat(draft.getEdges()).extracting(Edge::getEdgeId).containsExactly("edge-1");
        assertThat(draft.getBasePublishEventId()).isEqualTo(published.getPublishEventId());
        assertThat(published.getOutboxEntries()).singleElement()
                .extracting(RoadmapPublishedCurrent.OutboxEntry::getEventType).isEqualTo("INITIAL_BASELINE");

        var operationId = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(payment).reserveRoadmapCreation(eq(OWNER_ID), eq(PERIOD_ID), operationId.capture());
        verify(payment).commitRoadmapCreation(eq(OWNER_ID), eq(PERIOD_ID), eq(operationId.getValue()));
        verify(payment, never()).releaseRoadmapCreation(anyString(), anyString(), anyString());
    }

    @Test
    void rollsBackRoadmapAndPublishedAndReleasesQuotaWhenDraftInsertFails() {
        String roadmapId = newRoadmapId();
        mongo.insert(RoadmapDraft.builder().id(roadmapId).roadmapId(roadmapId)
                .name("pre-existing draft").nodes(List.of()).edges(List.of()).build());

        PaymentRestClient payment = configuredPaymentClient();
        RoadMapRepository roadmaps = repositoryPersistingToMongo(roadmapId);
        RoadmapService service = transactionalService(roadmaps, payment);

        assertThatThrownBy(() -> service.createFromAiGenerated(aiRequest()))
                .isInstanceOf(DuplicateKeyException.class);

        assertThat(mongo.findById(roadmapId, RoadMap.class)).isNull();
        assertThat(mongo.findById(roadmapId, RoadmapPublishedCurrent.class)).isNull();
        assertThat(mongo.findById(roadmapId, RoadmapDraft.class).getName()).isEqualTo("pre-existing draft");

        var operationId = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(payment).reserveRoadmapCreation(eq(OWNER_ID), eq(PERIOD_ID), operationId.capture());
        verify(payment).releaseRoadmapCreation(eq(OWNER_ID), eq(PERIOD_ID), eq(operationId.getValue()));
        verify(payment, never()).commitRoadmapCreation(anyString(), anyString(), anyString());
    }

    private static RoadMapRepository repositoryPersistingToMongo(String roadmapId) {
        RoadMapRepository roadmaps = mock(RoadMapRepository.class);
        when(roadmaps.countByOwnerIdAndCreationPeriodId(OWNER_ID, PERIOD_ID)).thenReturn(0L);
        when(roadmaps.save(any(RoadMap.class))).thenAnswer(invocation -> {
            RoadMap roadmap = invocation.getArgument(0);
            roadmap.setId(roadmapId);
            return mongo.save(roadmap);
        });
        return roadmaps;
    }

    private static PaymentRestClient configuredPaymentClient() {
        PaymentRestClient payment = mock(PaymentRestClient.class);
        when(payment.getPlanLimits()).thenReturn(new PlanLimitsResponse(5, 1, PERIOD_ID));
        return payment;
    }

    private static RoadmapService transactionalService(RoadMapRepository roadmaps, PaymentRestClient payment) {
        RoadmapService target = new RoadmapService(
                roadmaps,
                mock(RoadmapCategoryRepository.class),
                mock(RoadmapMapper.class),
                mock(RoadmapVersionService.class),
                mock(RoadmapUserNodeStatusRepository.class),
                mock(ReactionRepository.class),
                mock(NotificationStreamPublisher.class),
                mock(StorageRestClient.class),
                payment,
                mongo,
                mock(RoadmapCatalogEnricher.class),
                mock(com.techmap.classes.ClassRoadmapAllocationService.class));
        ProxyFactory proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(new MongoTransactionManager(databaseFactory),
                new AnnotationTransactionAttributeSource()));
        return (RoadmapService) proxy.getProxy();
    }

    private static AIGeneratedRoadmapImportRequest aiRequest() {
        return AIGeneratedRoadmapImportRequest.builder()
                .name("AI roadmap")
                .description("Generated for transaction verification")
                .nodes(List.of(
                        AINodeImportRequest.builder().nodeId("node-1").label("First node").content("One")
                                .nodeType("TOPIC_NODE").style(Map.of()).build(),
                        AINodeImportRequest.builder().nodeId("node-2").label("Second node").content("Two")
                                .nodeType("TOPIC_NODE").style(Map.of()).build()))
                .edges(List.of(AIEdgeImportRequest.builder().edgeId("edge-1").source("node-1")
                        .target("node-2").style(Map.of()).build()))
                .build();
    }

    private static String newRoadmapId() {
        return "ai-import-" + UUID.randomUUID();
    }
}
