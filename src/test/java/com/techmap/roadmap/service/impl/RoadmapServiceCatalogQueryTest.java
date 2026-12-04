package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.response.roadmap.RoadmapProgressResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapSourceResponse;
import com.techmap.roadmap.dto.response.roadmapcategory.RoadmapCategoryResponse;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.enums.EAccessStatusRoadmap;
import com.techmap.roadmap.mapper.RoadmapMapper;
import com.techmap.roadmap.messaging.NotificationStreamPublisher;
import com.techmap.roadmap.repository.impl.ReactionRepository;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.repository.impl.RoadmapCategoryRepository;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import com.techmap.roadmap.service.PaymentRestClient;
import com.techmap.roadmap.service.StorageRestClient;
import com.techmap.shared.exception.AppException;
import com.techmap.shared.exception.ErrorCode;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Roadmap list endpoints: optional categoryId / sort parameters and unchanged behaviour without them. */
@ExtendWith(MockitoExtension.class)
class RoadmapServiceCatalogQueryTest {

    @Mock RoadMapRepository roadMapRepository;
    @Mock RoadmapCategoryRepository roadmapCategoryRepository;
    @Mock RoadmapMapper roadmapMapper;
    @Mock RoadmapVersionService roadmapVersionService;
    @Mock RoadmapUserNodeStatusRepository nodeStatusRepo;
    @Mock ReactionRepository reactionRepository;
    @Mock NotificationStreamPublisher notificationStreamPublisher;
    @Mock StorageRestClient storageRestClient;
    @Mock PaymentRestClient paymentRestClient;
    @Mock MongoTemplate mongoTemplate;
    @Mock com.techmap.classes.ClassRoadmapAllocationService classRoadmapAllocationService;
    @Mock RoadmapCatalogEnricher roadmapCatalogEnricher;

    @InjectMocks
    RoadmapService roadmapService;

    private static final String CATEGORY_ID = "64b7f0f2a1b2c3d4e5f60718";

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.initSynchronization();
        var jwt = Jwt.withTokenValue("unit-fake").header("alg", "none").subject("user-1").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        lenient().when(roadmapMapper.toRoadmapResponse(any(RoadMap.class)))
                .thenAnswer(i -> com.techmap.roadmap.dto.response.roadmap.RoadmapResponse.builder()
                        .id(((RoadMap) i.getArgument(0)).getId()).build());
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
        SecurityContextHolder.clearContext();
    }

    private RoadMap roadmap(String id) {
        var roadmap = new RoadMap();
        roadmap.setId(id);
        return roadmap;
    }

    private void stubQueryResult(long total, RoadMap... items) {
        when(mongoTemplate.count(any(Query.class), eq(RoadMap.class))).thenReturn(total);
        when(mongoTemplate.find(any(Query.class), eq(RoadMap.class))).thenReturn(List.of(items));
    }

    private Query capturedFindQuery() {
        var captor = ArgumentCaptor.forClass(Query.class);
        verify(mongoTemplate).find(captor.capture(), eq(RoadMap.class));
        return captor.getValue();
    }

    private Query capturedCountQuery() {
        var captor = ArgumentCaptor.forClass(Query.class);
        verify(mongoTemplate).count(captor.capture(), eq(RoadMap.class));
        return captor.getValue();
    }

    // ---- compatibility: no new parameters keeps the old repository path ----

    // ---- shared list: one item per roadmap, one source per way of reaching it ----

    private static RoadmapResponse classRow(String roadmapId, String allocationId, String className, String name,
            int done, String updatedAt) {
        var progress = RoadmapProgressResponse.builder().done(done).total(8).build();
        return RoadmapResponse.builder().id(roadmapId).name(name).nodes(List.of()).edges(List.of())
                .classId("class-" + allocationId).className(className).allocationId(allocationId).progress(progress)
                .updatedAt(Instant.parse(updatedAt))
                .category(RoadmapCategoryResponse.builder().id(CATEGORY_ID).build())
                .sources(List.of(RoadmapSourceResponse.builder().kind(RoadmapSourceResponse.Kind.CLASS)
                        .classId("class-" + allocationId).className(className).allocationId(allocationId)
                        .progress(progress).build()))
                .build();
    }

    /** One directly shared roadmap whose working name differs from the Published name. */
    private void directShare(String roadmapId) {
        when(roadMapRepository.findSharedRoadmaps(eq("user-1"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(roadmap(roadmapId))));
        when(roadmapMapper.toRoadmapResponse(any(RoadMap.class))).thenAnswer(i -> RoadmapResponse.builder()
                .id(roadmapId).name("Secret Draft").totalStar(0)
                .progress(RoadmapProgressResponse.builder().done(1).total(9).build())
                .updatedAt(Instant.parse("2026-12-31T00:00:00Z")).build());
    }

    private void assigned(RoadmapResponse... rows) {
        when(classRoadmapAllocationService.listSharedRoadmaps("user-1", null, null)).thenReturn(List.of(rows));
    }

    @Test
    void twoClassesAndADirectShareBecomeOneItemWithSeparateProgress() {
        directShare("shared");
        assigned(classRow("shared", "b", "Beta class", "Published name", 3, "2026-11-02T00:00:00Z"),
                classRow("shared", "a", "Alpha class", "Published name", 0, "2026-11-02T00:00:00Z"));

        var result = roadmapService.getAccessibleRoadmaps(1, 6, null, null, null);

        assertThat(result.getTotalElements()).isEqualTo(1);
        var item = result.getData().getFirst();
        assertThat(item.getName()).isEqualTo("Published name");
        assertThat(item.getSources()).extracting(RoadmapSourceResponse::getKind).containsExactly(
                RoadmapSourceResponse.Kind.CLASS, RoadmapSourceResponse.Kind.CLASS, RoadmapSourceResponse.Kind.DIRECT);
        assertThat(item.getSources()).extracting(RoadmapSourceResponse::getAllocationId).containsExactly("a", "b", null);
        assertThat(item.getSources()).extracting(source -> source.getProgress().getDone()).containsExactly(0, 3, 1);
        assertThat(item.getProgress()).isNull();
        assertThat(item.getClassId()).isNull();
        assertThat(item.getClassName()).isNull();
        assertThat(item.getAllocationId()).isNull();
        assertThat(item.getNodes()).isNull();
        assertThat(item.getUpdatedAt()).isEqualTo(Instant.parse("2026-11-02T00:00:00Z"));
        verify(roadMapRepository).findSharedRoadmaps("user-1", Pageable.unpaged());
    }

    @Test
    void totalCountsRoadmapsAndOneRoadmapIsNeverSplitAcrossPages() {
        when(roadMapRepository.findSharedRoadmaps(eq("user-1"), any(Pageable.class))).thenReturn(Page.empty());
        when(classRoadmapAllocationService.listSharedRoadmaps("user-1", null, null)).thenAnswer(call -> List.of(
                classRow("one", "a", "A", "Beta", 0, "2026-11-01T00:00:00Z"),
                classRow("two", "d", "D", "Alpha", 0, "2026-11-03T00:00:00Z"),
                classRow("one", "b", "B", "Beta", 0, "2026-11-01T00:00:00Z"),
                classRow("one", "c", "C", "Beta", 0, "2026-11-01T00:00:00Z")));

        var first = roadmapService.getAccessibleRoadmaps(1, 1, null, null, "name");
        var second = roadmapService.getAccessibleRoadmaps(2, 1, null, null, "name");

        assertThat(first.getTotalElements()).isEqualTo(2);
        assertThat(first.getTotalPages()).isEqualTo(2);
        assertThat(first.getData()).extracting(RoadmapResponse::getId).containsExactly("two");
        assertThat(second.getData()).singleElement().satisfies(item -> assertThat(item.getSources()).hasSize(3));
        assertThat(roadmapService.getAccessibleRoadmaps(1, 6, null, null, "updated").getData())
                .extracting(RoadmapResponse::getId).containsExactly("two", "one");
    }

    @Test
    void aSingleAssignmentKeepsItsClassContextOnTheItem() {
        when(roadMapRepository.findSharedRoadmaps(eq("user-1"), any(Pageable.class))).thenReturn(Page.empty());
        assigned(classRow("one", "a", "A", "Published name", 2, "2026-11-01T00:00:00Z"));

        var item = roadmapService.getAccessibleRoadmaps(1, 6, null, null, null).getData().getFirst();

        assertThat(item.getClassId()).isEqualTo("class-a");
        assertThat(item.getAllocationId()).isEqualTo("a");
        assertThat(item.getProgress().getDone()).isEqualTo(2);
        assertThat(item.getSources()).hasSize(1);
    }

    @Test
    void searchAndCategoryMatchThePublishedPartAndKeepEverySource() {
        directShare("shared");
        when(classRoadmapAllocationService.listSharedRoadmaps("user-1", null, null)).thenAnswer(call -> List.of(
                classRow("shared", "a", "A", "Published name", 0, "2026-11-01T00:00:00Z")));

        assertThat(roadmapService.getAccessibleRoadmaps(1, 6, "Secret Draft", null, null).getData()).isEmpty();
        assertThat(roadmapService.getAccessibleRoadmaps(1, 6, ".*", null, null).getData()).isEmpty();
        assertThat(roadmapService.getAccessibleRoadmaps(1, 6, " published ", CATEGORY_ID, null).getData())
                .singleElement().satisfies(item -> assertThat(item.getSources()).hasSize(2));
        assertThat(roadmapService.getAccessibleRoadmaps(1, 6, null, "another", null).getData()).isEmpty();
    }

    @Test
    void withoutAssignmentsEveryDirectShareCarriesItsOwnSingleSource() {
        directShare("direct");

        var item = roadmapService.getAccessibleRoadmaps(1, 6, null, null, null).getData().getFirst();

        assertThat(item.getSources()).singleElement().satisfies(source -> {
            assertThat(source.getKind()).isEqualTo(RoadmapSourceResponse.Kind.DIRECT);
            assertThat(source.getAllocationId()).isNull();
            assertThat(source.getProgress().getDone()).isEqualTo(1);
        });
        assertThat(item.getProgress().getDone()).isEqualTo(1);
    }

    @Test
    void pageAfterLastClassAllocationIsEmptyButRetainsCombinedTotal() {
        when(classRoadmapAllocationService.listSharedRoadmaps("user-1", null, null)).thenReturn(List.of(
                com.techmap.roadmap.dto.response.roadmap.RoadmapResponse.builder().id("roadmap").allocationId("a").build()));
        when(roadMapRepository.findSharedRoadmaps(eq("user-1"), any(Pageable.class))).thenReturn(Page.empty());
        var result = roadmapService.getAccessibleRoadmaps(3, 10, null, null, null);
        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getTotalPages()).isEqualTo(1);
        assertThat(result.getData()).isEmpty();
    }

    @Test
    void withoutNewParametersTheExistingRepositoryQueriesAreUsedForAllThreeLists() {
        Page<RoadMap> empty = new PageImpl<>(List.of());
        when(roadMapRepository.findAllByOwnerIdAndIsDeletedFalse(eq("user-1"), any(Pageable.class))).thenReturn(empty);
        when(roadMapRepository.findSharedRoadmaps(eq("user-1"), any(Pageable.class))).thenReturn(empty);
        when(roadMapRepository.findAllByScopeAndIsDeletedFalse(eq(EAccessStatusRoadmap.PUBLIC), any(Pageable.class)))
                .thenReturn(empty);

        roadmapService.getMyRoadMap(1, 10, null, null, true, true, null, null);
        roadmapService.getAccessibleRoadmaps(1, 10, null, null, null);
        roadmapService.getPublicRoadmaps(1, 10, null, null, null);
        // blank values behave like missing values
        roadmapService.getPublicRoadmaps(1, 10, null, "  ", " ");

        verify(roadMapRepository).findAllByOwnerIdAndIsDeletedFalse(eq("user-1"), any(Pageable.class));
        verify(roadMapRepository).findSharedRoadmaps(eq("user-1"), any(Pageable.class));
        verify(roadMapRepository, org.mockito.Mockito.times(2))
                .findAllByScopeAndIsDeletedFalse(eq(EAccessStatusRoadmap.PUBLIC), any(Pageable.class));
        verify(mongoTemplate, never()).count(any(Query.class), eq(RoadMap.class));
    }

    @Test
    void searchWithoutNewParametersStillUsesTheNameRegexRepositoryQuery() {
        when(roadMapRepository.findAllByScopeAndIsDeletedFalseAndNameRegex(eq(EAccessStatusRoadmap.PUBLIC), anyString(),
                any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

        roadmapService.getPublicRoadmaps(1, 10, "java", null, null);

        verify(roadMapRepository).findAllByScopeAndIsDeletedFalseAndNameRegex(eq(EAccessStatusRoadmap.PUBLIC),
                anyString(), any(Pageable.class));
    }

    // ---- category filter ----

    @Test
    void publicCategoryFilterOnlyMatchesPublicNotDeletedRoadmapsOfThatCategory() {
        stubQueryResult(1, roadmap("r1"));

        var result = roadmapService.getPublicRoadmaps(1, 6, null, CATEGORY_ID, null);

        Document query = capturedFindQuery().getQueryObject();
        String rendered = query.toString();
        assertThat(rendered).contains("scope").contains("PUBLIC").contains("isDeleted").contains("category.$id")
                .contains(CATEGORY_ID);
        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(capturedCountQuery().getQueryObject().toString()).contains("PUBLIC");
        verifyNoInteractions(roadMapRepository);
    }

    @Test
    void totalElementsReflectsTheFilterNotTheWholeCollection() {
        stubQueryResult(7, roadmap("r1"), roadmap("r2"));

        var result = roadmapService.getPublicRoadmaps(1, 2, null, CATEGORY_ID, null);

        assertThat(result.getTotalElements()).isEqualTo(7);
        assertThat(result.getTotalPages()).isEqualTo(4);
        assertThat(result.getData()).hasSize(2);
    }

    @Test
    void unknownCategoryReturnsAnEmptyPage() {
        stubQueryResult(0);

        var result = roadmapService.getPublicRoadmaps(1, 6, null, "does-not-exist", null);

        assertThat(result.getData()).isEmpty();
        assertThat(result.getTotalElements()).isZero();
    }

    @Test
    void myRoadmapsFilterStaysLimitedToTheCaller() {
        stubQueryResult(0);

        roadmapService.getMyRoadMap(1, 6, "web", null, true, true, CATEGORY_ID, null);

        String rendered = capturedFindQuery().getQueryObject().toString();
        assertThat(rendered).contains("ownerId").contains("user-1").contains("isDeleted").contains("name")
                .contains(CATEGORY_ID);
    }

    @Test
    void accessibleFilterStaysLimitedToRoadmapsSharedWithTheCaller() {
        stubQueryResult(0);

        roadmapService.getAccessibleRoadmaps(1, 6, null, CATEGORY_ID, null);

        String rendered = capturedFindQuery().getQueryObject().toString();
        assertThat(rendered).contains("permissions").contains("user-1").contains("VIEW").contains("EDIT")
                .contains("isDeleted");
    }

    // ---- sort ----

    @Test
    void sortUpdatedOrdersByLastChangeDescendingWithStableTieBreak() {
        stubQueryResult(0);

        roadmapService.getMyRoadMap(1, 6, null, null, true, true, null, "updated");

        Document sort = capturedFindQuery().getSortObject();
        assertThat(sort.keySet()).containsExactly("updatedDate", "id");
        assertThat(sort.get("updatedDate")).isEqualTo(-1);
        assertThat(capturedFindQuery().getCollation()).isEmpty();
    }

    @Test
    void sortNameIsAscendingAndCaseInsensitive() {
        stubQueryResult(0);

        roadmapService.getPublicRoadmaps(1, 6, null, null, "NAME");

        var query = capturedFindQuery();
        assertThat(query.getSortObject().get("name")).isEqualTo(1);
        assertThat(query.getCollation()).isPresent();
        assertThat(query.getCollation().get().toDocument().get("strength")).isEqualTo(2);
    }

    @Test
    void sortAndCategoryCombineWithSearchAndPagination() {
        stubQueryResult(0);

        roadmapService.getPublicRoadmaps(3, 6, "java", CATEGORY_ID, "name");

        var query = capturedFindQuery();
        assertThat(query.getSkip()).isEqualTo(12);
        assertThat(query.getLimit()).isEqualTo(6);
        assertThat(query.getQueryObject().toString()).contains("java").contains(CATEGORY_ID);
    }

    @Test
    void unknownSortIsRejectedBeforeAnyQuery() {
        assertThatThrownBy(() -> roadmapService.getPublicRoadmaps(1, 6, null, null, "stars"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.METHOD_ARGUMENT_NOT_VALID));
        assertThatThrownBy(() -> roadmapService.getMyRoadMap(1, 6, null, null, true, true, null, "stars"))
                .isInstanceOf(AppException.class);
        assertThatThrownBy(() -> roadmapService.getAccessibleRoadmaps(1, 6, null, null, "stars"))
                .isInstanceOf(AppException.class);

        verifyNoInteractions(mongoTemplate, roadMapRepository);
    }

    // ---- enrichment is requested with the right source ----

    @Test
    void eachListAsksForTheMatchingPreviewSource() {
        Page<RoadMap> one = new PageImpl<>(List.of(roadmap("r1")));
        when(roadMapRepository.findAllByOwnerIdAndIsDeletedFalse(eq("user-1"), any(Pageable.class))).thenReturn(one);
        when(roadMapRepository.findSharedRoadmaps(eq("user-1"), any(Pageable.class))).thenReturn(one);
        when(roadMapRepository.findAllByScopeAndIsDeletedFalse(eq(EAccessStatusRoadmap.PUBLIC), any(Pageable.class)))
                .thenReturn(one);

        roadmapService.getMyRoadMap(1, 6, null, null, true, true, null, null);
        roadmapService.getAccessibleRoadmaps(1, 6, null, null, null);
        roadmapService.getPublicRoadmaps(1, 6, null, null, null);

        verify(roadmapCatalogEnricher).enrich(any(), any(), any(), eq("user-1"),
                eq(RoadmapCatalogEnricher.Source.OWNER));
        verify(roadmapCatalogEnricher).enrich(any(), any(), any(), eq("user-1"),
                eq(RoadmapCatalogEnricher.Source.BY_PERMISSION));
        // anonymous-safe: the test thread is authenticated, so the public list also receives the caller id
        verify(roadmapCatalogEnricher).enrich(any(), any(), any(), eq("user-1"),
                eq(RoadmapCatalogEnricher.Source.PUBLISHED));
    }

    @Test
    void publicListStillHidesNodesAndEdgesAndMyListStillHonoursTheNodeEdgeFlags() {
        var graph = (java.util.function.Supplier<com.techmap.roadmap.dto.response.roadmap.RoadmapResponse>) () ->
                com.techmap.roadmap.dto.response.roadmap.RoadmapResponse.builder().id("r1")
                        .nodes(List.of(com.techmap.roadmap.dto.response.roadmap.NodeResponse.builder().nodeId("n").build()))
                        .edges(List.of(new com.techmap.roadmap.entity.Edge())).build();
        when(roadmapMapper.toRoadmapResponse(any(RoadMap.class))).thenAnswer(i -> graph.get());
        Page<RoadMap> one = new PageImpl<>(List.of(roadmap("r1")));
        when(roadMapRepository.findAllByScopeAndIsDeletedFalse(eq(EAccessStatusRoadmap.PUBLIC), any(Pageable.class)))
                .thenReturn(one);
        when(roadMapRepository.findAllByOwnerIdAndIsDeletedFalse(eq("user-1"), any(Pageable.class))).thenReturn(one);

        var publicItem = roadmapService.getPublicRoadmaps(1, 6, null, null, null).getData().get(0);
        var mineWithGraph = roadmapService.getMyRoadMap(1, 6, null, null, true, true, null, null).getData().get(0);
        var mineWithoutGraph = roadmapService.getMyRoadMap(1, 6, null, null, false, false, null, null).getData().get(0);

        assertThat(publicItem.getNodes()).isNull();
        assertThat(publicItem.getEdges()).isNull();
        assertThat(mineWithGraph.getNodes()).hasSize(1);
        assertThat(mineWithGraph.getEdges()).hasSize(1);
        assertThat(mineWithoutGraph.getNodes()).isNull();
        assertThat(mineWithoutGraph.getEdges()).isNull();
    }

    @Test
    void publicListForAnAnonymousCallerPassesNoViewerId() {
        SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.AnonymousAuthenticationToken("key", "anonymousUser",
                        org.springframework.security.core.authority.AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        Page<RoadMap> one = new PageImpl<>(List.of(roadmap("r1")));
        when(roadMapRepository.findAllByScopeAndIsDeletedFalse(eq(EAccessStatusRoadmap.PUBLIC), any(Pageable.class)))
                .thenReturn(one);

        roadmapService.getPublicRoadmaps(1, 6, null, null, null);

        verify(roadmapCatalogEnricher).enrich(any(), any(), any(), eq((String) null),
                eq(RoadmapCatalogEnricher.Source.PUBLISHED));
    }
}
