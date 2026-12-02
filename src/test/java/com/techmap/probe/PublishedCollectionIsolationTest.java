package com.techmap.probe;

import com.techmap.learning.knowledgecheck.KnowledgeCheckDraft.Actor;
import com.techmap.learning.knowledgecheck.KnowledgeCheckDraftService.DraftException;
import com.techmap.learning.entity.FlashcardSet;
import com.techmap.learning.knowledgecheck.KnowledgeCheckSourceTransactions;
import com.techmap.learning.knowledgecheck.RoadmapPublishedSource;
import com.techmap.learning.knowledgecheck.StoredNodeKnowledgeCheckSource;
import com.techmap.roadmap.config.aop.aspect.CheckRoadmapAccessAspect;
import com.techmap.roadmap.controller.RoadmapVersionController;
import com.techmap.roadmap.entity.*;
import com.techmap.roadmap.enums.*;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.NodeContentSourceResolver;
import com.techmap.roadmap.service.impl.RoadmapVersionService;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import java.util.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Verifies version queries against BSON fixtures without a Mongo server. */
class PublishedCollectionIsolationTest {
    static final String SECRET = "<p>owner only snapshot</p>";

    final MongoMappingContext mapping = new MongoMappingContext();
    MappingMongoConverter converter;
    final MongoTemplate mongo = mock(MongoTemplate.class);
    final RoadMapRepository roadmaps = mock(RoadMapRepository.class);
    /** Stored form of whatever the knowledge-check publish inserted. */
    final org.bson.Document stored = new org.bson.Document();
    final org.bson.Document legacy = new org.bson.Document();
    StoredNodeKnowledgeCheckSource source;
    RoadMap root;
    RoadmapVersionService versions;

    @BeforeEach void setup() {
        var conversions = MongoCustomConversions.create(adapter -> {});
        mapping.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        mapping.afterPropertiesSet();
        converter = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, mapping);
        converter.setCustomConversions(conversions);
        converter.afterPropertiesSet();
        root = RoadMap.builder().ownerId("owner").name("AI roadmap").scope(EAccessStatusRoadmap.PUBLIC).sourceRevision(0L)
                .nodes(List.of(Node.builder().nodeId("n").label("Lesson").content(SECRET).build()))
                .edges(List.of()).resources(List.of()).permissions(new ArrayList<>()).build();
        root.setId("r");
        when(roadmaps.findByIdAndIsDeletedFalse("r")).thenReturn(Optional.of(root));
        when(roadmaps.findById("r")).thenReturn(Optional.of(root));
        versions = new RoadmapVersionService(mongo, null, null);
        publishKnowledgeCheckSource();
        converter.write(RoadmapPublishedVersion.builder().id("legacy").roadmapId("r").versionNumber(1)
                .name("Published version").nodes(List.of(Node.builder().nodeId("n").content("published").build()))
                .edges(List.of()).build(), legacy);
        when(mongo.findOne(any(Query.class), eq(RoadmapPublishedVersion.class))).thenAnswer(call -> match(call.getArgument(0)));
    }

    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    /** Runs the real owner flow POST /knowledge-check/versions and keeps the inserted document. */
    void publishKnowledgeCheckSource() {
        var transactions = mock(KnowledgeCheckSourceTransactions.class);
        when(transactions.write(anyString(), any(), any())).thenAnswer(call -> ((Supplier<?>) call.getArgument(2)).get());
        when(mongo.insert(any(RoadmapPublishedSource.class))).thenAnswer(call -> {
            converter.write(call.getArgument(0), stored);
            return call.getArgument(0);
        });
        var draft = RoadmapDraft.builder().name("Private Draft").checkpointSequence(9)
                .nodes(root.getNodes()).edges(root.getEdges()).build();
        var resolver = mock(NodeContentSourceResolver.class);
        when(resolver.draft(root)).thenReturn(draft);
        when(mongo.findById("r", RoadmapDraft.class)).thenReturn(draft);
        source = new StoredNodeKnowledgeCheckSource(roadmaps, mongo, transactions, resolver);
        var teacher = new Actor("owner", true);
        source.publish(teacher, source.current(teacher, "r", "n"));
    }

    RoadmapPublishedVersion match(Query query) {
        return java.util.stream.Stream.of(legacy, stored)
                .filter(document -> document == stored || includeLegacy)
                .filter(document -> matches(query, document))
                .map(document -> converter.read(RoadmapPublishedVersion.class, document))
                .findFirst().orElse(null);
    }

    boolean includeLegacy;

    private boolean matches(Query query, org.bson.Document document) {
        return query.getQueryObject().entrySet().stream().allMatch(entry -> {
            var key = entry.getKey().equals("id") ? "_id" : entry.getKey();
            if (entry.getValue() instanceof org.bson.Document operator) {
                if (operator.containsKey("$exists")) return document.containsKey(key) == operator.getBoolean("$exists");
                if (operator.containsKey("$in")) return operator.getList("$in", String.class).contains(document.getString(key));
                throw new AssertionError("Unexpected filter " + operator);
            }
            return Objects.equals(document.get(key), entry.getValue());
        });
    }

    RoadmapVersionController secured() {
        var factory = new AspectJProxyFactory(new RoadmapVersionController(versions));
        factory.setProxyTargetClass(true);
        factory.addAspect(new CheckRoadmapAccessAspect(roadmaps));
        return factory.getProxy();
    }

    void anonymous() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "k", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));
    }

    void login(String user) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, "x", List.of()));
    }

    void shareViewOnly() {
        root.setScope(EAccessStatusRoadmap.GROUP);
        root.setPermissions(List.of(RoadMapAccessPermission.builder().userId("viewer").permission(ERoadMapPermission.VIEW).build()));
    }

    @Test void bothEntitiesUseOneCollectionAndTheSnapshotDecodesAsALegacyPublishedVersion() {
        assertThat(mapping.getRequiredPersistentEntity(RoadmapPublishedSource.class).getCollection())
                .isEqualTo(mapping.getRequiredPersistentEntity(RoadmapPublishedVersion.class).getCollection())
                .isEqualTo("RoadmapPublishedVersion");
        assertThat(stored).containsKeys("_id", "roadmapId", "ownerId", "nodes").doesNotContainKeys("versionNumber", "requestKey");
        var decoded = converter.read(RoadmapPublishedVersion.class, stored);
        assertThat(decoded.getVersionNumber()).isZero();
        assertThat(decoded.getNodes()).extracting(Node::getContent).containsExactly(SECRET);
    }

    @Test void snapshotIsUnavailableToAnonymousAndViewOnlyCallers() {
        anonymous();
        assertVersionMissing(() -> secured().getCurrent("r"));
        shareViewOnly();
        login("viewer");
        assertVersionMissing(() -> secured().getCurrent("r"));
        assertVersionMissing(() -> secured().getLatest("r"));
        assertVersionMissing(() -> secured().getVersion("r", stored.getString("_id")));
        when(mongo.find(any(Query.class), eq(RoadmapPublishedVersion.class))).thenAnswer(call -> {
            var result = match(call.getArgument(0));
            return result == null ? List.of() : List.of(result);
        });
        assertThat(versions.getCurrentSummaries(List.of("r"))).isEmpty();
    }

    @Test void trueVersionIsAvailableAndSnapshotIdStillCannotBeRead() {
        includeLegacy = true;
        shareViewOnly();
        login("viewer");
        assertThat(secured().getCurrent("r").getResult().name()).isEqualTo("Published version");
        assertThat(secured().getLatest("r").getResult().getName()).isEqualTo("Published version");
        assertThat(secured().getVersion("r", "legacy").getResult().getName()).isEqualTo("Published version");
        assertVersionMissing(() -> secured().getVersion("r", stored.getString("_id")));
    }

    @Test void onlyOneLegacyClassSnapshotCanSupplyPublishedAndFlashcards() {
        assertThat(mapping.getRequiredPersistentEntity(LegacyClassPublishedSnapshot.class).getCollection())
                .isEqualTo("PublishedRoadmapVersion");
        when(mongo.exists(any(Query.class), eq(RoadmapPublishedVersion.class)))
                .thenAnswer(call -> match(call.getArgument(0)) != null);
        var classSnapshot = new LegacyClassPublishedSnapshot();
        classSnapshot.setRoadmapId("r");
        classSnapshot.setName("Legacy class");
        var flashcards = FlashcardSet.builder().build();
        classSnapshot.setFlashcards(List.of(flashcards));
        when(mongo.find(any(Query.class), eq(LegacyClassPublishedSnapshot.class)))
                .thenReturn(List.of(classSnapshot));
        assertThat(versions.getCurrent("r").name()).isEqualTo("Legacy class");
        assertThat(versions.getLegacyClassFlashcards("r")).containsExactly(flashcards);
        when(mongo.find(any(Query.class), eq(LegacyClassPublishedSnapshot.class)))
                .thenReturn(List.of(classSnapshot, new LegacyClassPublishedSnapshot()));
        assertVersionMissing(() -> versions.getCurrent("r"));
        assertThat(versions.getLegacyClassFlashcards("r")).isEmpty();
    }

    private void assertVersionMissing(Runnable read) {
        assertThatThrownBy(read::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ROADMAP_VERSION_NOT_FOUND));
    }

    @Test void outsidersOfAGroupRoadmapAreStillRejected() {
        root.setScope(EAccessStatusRoadmap.GROUP);
        login("outsider");
        for (Runnable read : List.<Runnable>of(() -> secured().getCurrent("r"), () -> secured().getLatest("r"))) {
            assertThatThrownBy(read::run).isInstanceOfSatisfying(AppException.class,
                    e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CANNOT_ACCESS_RESOURCE));
        }
    }

    @Test void ownerOnlyReadsKnowledgeCheckSnapshotsFromTheSharedCollection() {
        when(mongo.find(any(Query.class), eq(RoadmapPublishedSource.class))).thenAnswer(call ->
                java.util.stream.Stream.of(legacy, stored)
                        .filter(document -> matches(call.getArgument(0), document))
                        .map(document -> converter.read(RoadmapPublishedSource.class, document)).toList());
        when(mongo.findOne(any(Query.class), eq(RoadmapPublishedSource.class))).thenAnswer(call ->
                java.util.stream.Stream.of(legacy, stored)
                        .filter(document -> matches(call.getArgument(0), document))
                        .map(document -> converter.read(RoadmapPublishedSource.class, document)).findFirst().orElse(null));
        var owner = new Actor("owner", true);
        assertThat(source.versions(owner, "r")).extracting(RoadmapPublishedSource.Summary::versionId)
                .containsExactly(stored.getString("_id"));
        assertThat(source.current(owner, "r", "n", stored.getString("_id")).versionId())
                .isEqualTo(stored.getString("_id"));
        assertThatThrownBy(() -> source.current(owner, "r", "n", "legacy")).isInstanceOf(DraftException.class);
    }
}
