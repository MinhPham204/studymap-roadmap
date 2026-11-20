package com.techmap.roadmap.service.impl;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.techmap.roadmap.dto.response.roadmap.RoadmapResponse;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.entity.RoadmapCategory;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.mapper.RoadmapMapper;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.roadmap.repository.impl.ReactionRepository;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import com.techmap.roadmap.service.PaymentRestClient;
import com.techmap.roadmap.service.StorageRestClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Runs the catalog list queries against a real MongoDB in a throw-away database that this test creates and drops.
 * Enable with ROADMAP_CATALOG_TEST_MONGO_URI (a test or local server, never a shared environment).
 */
@EnabledIfEnvironmentVariable(named = "ROADMAP_CATALOG_TEST_MONGO_URI", matches = ".+")
class RoadmapCatalogMongoIntegrationTest {

    private MongoClient client;
    private MongoTemplate mongo;
    private String database;
    private RoadmapService service;
    private RoadmapCategory backend;
    private RoadmapCategory frontend;

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.initSynchronization();
        database = "catalog_" + UUID.randomUUID().toString().replace("-", "");
        client = MongoClients.create(System.getenv("ROADMAP_CATALOG_TEST_MONGO_URI"));
        mongo = new MongoTemplate(new SimpleMongoClientDatabaseFactory(client, database));

        var mapper = mock(RoadmapMapper.class);
        when(mapper.toRoadmapResponse(any(RoadMap.class))).thenAnswer(invocation -> {
            RoadMap roadmap = invocation.getArgument(0);
            return RoadmapResponse.builder().id(roadmap.getId()).name(roadmap.getName()).build();
        });
        service = new RoadmapService(mock(RoadMapRepository.class), mock(RoadmapCategoryRepository.class), mapper,
                mock(RoadmapVersionService.class), mock(RoadmapUserNodeStatusRepository.class),
                mock(ReactionRepository.class), mock(NotificationStreamPublisher.class),
                mock(StorageRestClient.class), mock(PaymentRestClient.class), mongo,
                mock(RoadmapCatalogEnricher.class), mock(com.techmap.classes.ClassRoadmapAllocationService.class));

        backend = mongo.save(RoadmapCategory.builder().name("Backend").description("b").build());
        frontend = mongo.save(RoadmapCategory.builder().name("Frontend").description("f").build());

        var jwt = Jwt.withTokenValue("it").header("alg", "none").subject("teacher").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
        SecurityContextHolder.clearContext();
        if (client != null) {
            client.getDatabase(database).drop();
            client.close();
        }
    }

    private RoadMap save(String name, String owner, EAccessStatusRoadmap scope, RoadmapCategory category,
            boolean deleted, String updated, List<RoadMapAccessPermission> permissions) {
        var roadmap = new RoadMap();
        roadmap.setName(name);
        roadmap.setOwnerId(owner);
        roadmap.setScope(scope);
        roadmap.setCategory(category);
        roadmap.setIsDeleted(deleted);
        roadmap.setUpdatedDate(updated == null ? null : Date.from(java.time.Instant.parse(updated)));
        roadmap.setPermissions(permissions == null ? List.of() : permissions);
        return mongo.save(roadmap);
    }

    private static List<String> names(com.techmap.roadmap.dto.response.PageResponse<RoadmapResponse> page) {
        return page.getData().stream().map(RoadmapResponse::getName).toList();
    }

    @Test
    void publicCategoryFilterReturnsOnlyPublicNotDeletedRoadmapsOfThatCategory() {
        save("api-public", "o", EAccessStatusRoadmap.PUBLIC, backend, false, null, null);
        save("api-private", "o", EAccessStatusRoadmap.GROUP, backend, false, null, null);
        save("api-deleted", "o", EAccessStatusRoadmap.PUBLIC, backend, true, null, null);
        save("ui-public", "o", EAccessStatusRoadmap.PUBLIC, frontend, false, null, null);

        var page = service.getPublicRoadmaps(1, 10, null, backend.getId(), null);

        assertThat(names(page)).containsExactly("api-public");
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    void unknownCategoryAndEmptyResultAreAnEmptyPage() {
        save("api-public", "o", EAccessStatusRoadmap.PUBLIC, backend, false, null, null);

        var page = service.getPublicRoadmaps(1, 10, null, "000000000000000000000000", null);

        assertThat(page.getData()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    @Test
    void sortUpdatedIsNewestFirstAndPaginationIsStable() {
        save("old", "o", EAccessStatusRoadmap.PUBLIC, backend, false, "2026-01-01T00:00:00Z", null);
        save("newest", "o", EAccessStatusRoadmap.PUBLIC, backend, false, "2026-11-01T00:00:00Z", null);
        save("middle", "o", EAccessStatusRoadmap.PUBLIC, backend, false, "2026-06-01T00:00:00Z", null);

        assertThat(names(service.getPublicRoadmaps(1, 10, null, null, "updated")))
                .containsExactly("newest", "middle", "old");
        assertThat(names(service.getPublicRoadmaps(1, 2, null, null, "updated"))).containsExactly("newest", "middle");
        assertThat(names(service.getPublicRoadmaps(2, 2, null, null, "updated"))).containsExactly("old");
    }

    @Test
    void sortNameIgnoresCase() {
        save("banana", "o", EAccessStatusRoadmap.PUBLIC, backend, false, null, null);
        save("Cherry", "o", EAccessStatusRoadmap.PUBLIC, backend, false, null, null);
        save("apple", "o", EAccessStatusRoadmap.PUBLIC, backend, false, null, null);
        save("Banana split", "o", EAccessStatusRoadmap.PUBLIC, backend, false, null, null);

        assertThat(names(service.getPublicRoadmaps(1, 10, null, null, "name")))
                .containsExactly("apple", "banana", "Banana split", "Cherry");
    }

    @Test
    void searchCategoryAndSortCombine() {
        save("Java basics", "o", EAccessStatusRoadmap.PUBLIC, backend, false, null, null);
        save("Advanced Java", "o", EAccessStatusRoadmap.PUBLIC, backend, false, null, null);
        save("Java for UI", "o", EAccessStatusRoadmap.PUBLIC, frontend, false, null, null);
        save("Python", "o", EAccessStatusRoadmap.PUBLIC, backend, false, null, null);

        var page = service.getPublicRoadmaps(1, 10, "java", backend.getId(), "name");

        assertThat(names(page)).containsExactly("Advanced Java", "Java basics");
        assertThat(page.getTotalElements()).isEqualTo(2);
    }

    @Test
    void myRoadmapsAreLimitedToTheCallerEvenWithFilters() {
        save("mine-api", "teacher", EAccessStatusRoadmap.GROUP, backend, false, null, null);
        save("mine-ui", "teacher", EAccessStatusRoadmap.GROUP, frontend, false, null, null);
        save("other-api", "someone-else", EAccessStatusRoadmap.PUBLIC, backend, false, null, null);
        save("mine-deleted", "teacher", EAccessStatusRoadmap.GROUP, backend, true, null, null);

        var page = service.getMyRoadMap(1, 10, null, null, true, true, backend.getId(), "name");

        assertThat(names(page)).containsExactly("mine-api");
    }

    @Test
    void accessibleListOnlyContainsRoadmapsSharedWithTheCaller() {
        var viewTeacher = List.of(RoadMapAccessPermission.builder().userId("teacher")
                .permission(ERoadMapPermission.VIEW).build());
        var editTeacher = List.of(RoadMapAccessPermission.builder().userId("teacher")
                .permission(ERoadMapPermission.EDIT).build());
        var ownerOnly = List.of(RoadMapAccessPermission.builder().userId("teacher")
                .permission(ERoadMapPermission.OWNER).build());
        var viewOther = List.of(RoadMapAccessPermission.builder().userId("another")
                .permission(ERoadMapPermission.VIEW).build());
        save("shared-view", "o", EAccessStatusRoadmap.GROUP, backend, false, null, viewTeacher);
        save("shared-edit", "o", EAccessStatusRoadmap.GROUP, backend, false, null, editTeacher);
        save("owner-entry", "o", EAccessStatusRoadmap.GROUP, backend, false, null, ownerOnly);
        save("not-mine", "o", EAccessStatusRoadmap.GROUP, backend, false, null, viewOther);
        save("shared-deleted", "o", EAccessStatusRoadmap.GROUP, backend, true, null, viewTeacher);
        save("shared-ui", "o", EAccessStatusRoadmap.GROUP, frontend, false, null, viewTeacher);

        var page = service.getAccessibleRoadmaps(1, 10, null, backend.getId(), "name");

        assertThat(names(page)).containsExactly("shared-edit", "shared-view");
        assertThat(page.getTotalElements()).isEqualTo(2);
    }
}
