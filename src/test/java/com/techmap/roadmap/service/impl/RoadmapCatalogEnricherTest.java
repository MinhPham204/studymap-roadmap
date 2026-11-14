package com.techmap.roadmap.service.impl;

import com.techmap.roadmap.dto.response.roadmap.RoadmapPreviewResponse;
import com.techmap.roadmap.dto.response.roadmap.RoadmapResponse;
import com.techmap.roadmap.entity.Edge;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.NodeProgressTracking;
import com.techmap.roadmap.entity.ResourceNode;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.entity.RoadMapAccessPermission;
import com.techmap.roadmap.entity.RoadmapPublishedCurrent;
import com.techmap.roadmap.enums.ENodeStatus;
import com.techmap.roadmap.enums.ERoadMapPermission;
import com.techmap.roadmap.repository.impl.RoadmapUserNodeStatusRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RoadmapCatalogEnricherTest {

    @Mock
    RoadmapUserNodeStatusRepository nodeStatusRepo;

    @InjectMocks
    RoadmapCatalogEnricher enricher;

    private static Node node(String id, String label, Object position, Object measured) {
        Map<String, Object> style = new java.util.HashMap<>();
        if (position != null) {
            style.put("position", position);
        }
        if (measured != null) {
            style.put("measured", measured);
        }
        return Node.builder().nodeId(id).label(label).content("SECRET CONTENT " + id)
                .resources(List.of(ResourceNode.builder().resourceId("res-" + id).title("Lesson").build()))
                .style(style).build();
    }

    private static Node positioned(String id, double x, double y) {
        return node(id, "Node " + id, Map.of("x", x, "y", y), Map.of("width", 150, "height", 40));
    }

    private static RoadMap roadmap(String id, String owner, List<Node> nodes) {
        var roadmap = new RoadMap();
        roadmap.setId(id);
        roadmap.setOwnerId(owner);
        roadmap.setNodes(nodes);
        roadmap.setEdges(List.of());
        roadmap.setPermissions(List.of());
        return roadmap;
    }

    private static NodeProgressTracking tracking(String roadmapId, String nodeId, ENodeStatus status) {
        var tracking = new NodeProgressTracking();
        tracking.setRoadmapId(roadmapId);
        tracking.setNodeId(nodeId);
        tracking.setTrackingStatus(status);
        return tracking;
    }

    private static RoadmapPublishedCurrent published(String roadmapId, List<Node> nodes, Instant at) {
        return RoadmapPublishedCurrent.builder().roadmapId(roadmapId).nodes(nodes).edges(List.of())
                .publishedAt(at).build();
    }

    // ---- 3.1 preview mapping ----

    @Test
    void previewKeepsPositionSizeLabelAndEdgesAndNothingElse() {
        var preview = RoadmapCatalogEnricher.toPreview(
                List.of(positioned("a", 10, 20), positioned("b", 10, 200)),
                List.of(Edge.builder().edgeId("e1").source("a").target("b").build()));

        assertThat(preview.getNodes()).hasSize(2);
        var first = preview.getNodes().get(0);
        assertThat(first.getId()).isEqualTo("a");
        assertThat(first.getLabel()).isEqualTo("Node a");
        assertThat(first.getX()).isEqualTo(10.0);
        assertThat(first.getY()).isEqualTo(20.0);
        assertThat(first.getWidth()).isEqualTo(150.0);
        assertThat(first.getHeight()).isEqualTo(40.0);
        assertThat(preview.getEdges()).hasSize(1);
        assertThat(preview.getEdges().get(0).getSource()).isEqualTo("a");
        assertThat(preview.getEdges().get(0).getTarget()).isEqualTo("b");
        // the DTO has no field that could carry content, resources or answers
        assertThat(RoadmapPreviewResponse.PreviewNode.class.getDeclaredFields())
                .extracting(java.lang.reflect.Field::getName)
                .containsExactlyInAnyOrder("id", "label", "x", "y", "width", "height", "type", "resourceCount");
        assertThat(preview.toString()).doesNotContain("SECRET CONTENT").doesNotContain("Lesson");
    }

    @Test
    void previewCarriesNodeTypeAndResourceCountButNoResourceData() {
        var topic = positioned("t", 0, 0);
        topic.setNodeType(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE);
        topic.setResources(java.util.Arrays.asList(
                ResourceNode.builder().resourceId("r1").title("Secret lesson title").build(),
                ResourceNode.builder().resourceId("r2").title("Another").build(),
                null));
        var title = positioned("start", 0, 100);
        title.setNodeType(com.techmap.roadmap.enums.ENodeType.NO_TOPIC_NODE);
        title.setResources(null);
        var legacy = positioned("legacy", 0, 200);
        legacy.setNodeType(null);
        legacy.setResources(List.of());

        var nodes = RoadmapCatalogEnricher.toPreview(List.of(topic, title, legacy), List.of()).getNodes();

        assertThat(nodes.get(0).getType()).isEqualTo(com.techmap.roadmap.enums.ENodeType.TOPIC_NODE);
        assertThat(nodes.get(0).getResourceCount()).isEqualTo(2);
        assertThat(nodes.get(1).getType()).isEqualTo(com.techmap.roadmap.enums.ENodeType.NO_TOPIC_NODE);
        assertThat(nodes.get(1).getResourceCount()).isZero();
        assertThat(nodes.get(2).getType()).isNull();
        assertThat(nodes.get(2).getResourceCount()).isZero();
        assertThat(nodes.toString()).doesNotContain("Secret lesson title").doesNotContain("r1");
    }

    @Test
    void previewReturnsNullCoordinatesForMissingOrMalformedStyle() {
        var preview = RoadmapCatalogEnricher.toPreview(List.of(
                node("no-style", "A", null, null),
                node("bad-types", "B", "not a map", List.of(1, 2)),
                node("text-values", "C", Map.of("x", "10", "y", "20"), Map.of("width", "150")),
                node("nan", "D", Map.of("x", Double.NaN, "y", 5), Map.of("width", 150, "height", 40))),
                null);

        assertThat(preview.getNodes()).hasSize(4);
        assertThat(preview.getNodes()).allSatisfy(item -> {
            assertThat(item.getId()).isNotBlank();
        });
        assertThat(preview.getNodes().get(0).getX()).isNull();
        assertThat(preview.getNodes().get(1).getX()).isNull();
        assertThat(preview.getNodes().get(1).getWidth()).isNull();
        assertThat(preview.getNodes().get(2).getX()).isNull();
        assertThat(preview.getNodes().get(3).getX()).isNull();
        assertThat(preview.getNodes().get(3).getY()).isEqualTo(5.0);
        assertThat(preview.getEdges()).isEmpty();
    }

    @Test
    void previewOfEmptyRoadmapHasEmptyListsNotNull() {
        var preview = RoadmapCatalogEnricher.toPreview(null, null);

        assertThat(preview.getNodes()).isEmpty();
        assertThat(preview.getEdges()).isEmpty();
        assertThat(RoadmapCatalogEnricher.toPreview(List.of(), List.of()).getNodes()).isEmpty();
    }

    @Test
    void previewTruncatesLongLabelsAndSkipsEdgesWithoutEnds() {
        var preview = RoadmapCatalogEnricher.toPreview(
                List.of(node("a", "x".repeat(100), Map.of("x", 1, "y", 2), null)),
                java.util.Arrays.asList(
                        Edge.builder().source("a").target(null).build(),
                        null,
                        Edge.builder().source("a").target("b").build()));

        assertThat(preview.getNodes().get(0).getLabel()).hasSize(RoadmapCatalogEnricher.LABEL_MAX_LENGTH);
        assertThat(preview.getEdges()).hasSize(1);
    }

    // ---- 3.2 source by permission and updatedAt ----

    @Test
    void ownerSeesWorkingCopyWithDraftNodeAndLatestChangeTime() {
        var roadmap = roadmap("r1", "teacher", List.of(positioned("a", 0, 0), positioned("draft-only", 0, 100)));
        roadmap.setUpdatedDate(Date.from(Instant.parse("2026-11-01T00:00:00Z")));
        roadmap.setRealtimeMillis(Instant.parse("2026-11-10T10:00:00Z").toEpochMilli());
        var response = RoadmapResponse.builder().id("r1").build();
        var publishedCurrent = published("r1", List.of(positioned("a", 0, 0)), Instant.parse("2026-10-01T00:00:00Z"));
        when(nodeStatusRepo.findAllByUserIdAndRoadmapIdInAndAllocationIdIsNull(eq("teacher"), anyCollection()))
                .thenReturn(List.of());

        enricher.enrich(List.of(roadmap), List.of(response), Map.of("r1", publishedCurrent), "teacher",
                RoadmapCatalogEnricher.Source.OWNER);

        assertThat(response.getPreview().getNodes()).extracting(RoadmapPreviewResponse.PreviewNode::getId)
                .containsExactly("a", "draft-only");
        assertThat(response.getUpdatedAt()).isEqualTo(Instant.parse("2026-11-10T10:00:00Z"));
    }

    @Test
    void viewOnlyUserSeesPublishedNotDraftAndPublishTime() {
        var roadmap = roadmap("r1", "teacher", List.of(positioned("a", 0, 0), positioned("node-x", 0, 100)));
        roadmap.setPermissions(List.of(RoadMapAccessPermission.builder().userId("student")
                .permission(ERoadMapPermission.VIEW).build()));
        roadmap.setUpdatedDate(Date.from(Instant.parse("2026-11-10T00:00:00Z")));
        var publishedAt = Instant.parse("2026-11-01T08:00:00Z");
        var response = RoadmapResponse.builder().id("r1").build();
        when(nodeStatusRepo.findAllByUserIdAndRoadmapIdInAndAllocationIdIsNull(eq("student"), anyCollection()))
                .thenReturn(List.of());

        enricher.enrich(List.of(roadmap), List.of(response),
                Map.of("r1", published("r1", List.of(positioned("a", 0, 0)), publishedAt)), "student",
                RoadmapCatalogEnricher.Source.BY_PERMISSION);

        assertThat(response.getPreview().getNodes()).extracting(RoadmapPreviewResponse.PreviewNode::getId)
                .containsExactly("a");
        assertThat(response.getUpdatedAt()).isEqualTo(publishedAt);
    }

    @Test
    void editorSeesWorkingCopyEvenInSharedList() {
        var roadmap = roadmap("r1", "teacher", List.of(positioned("a", 0, 0), positioned("draft", 0, 100)));
        roadmap.setPermissions(List.of(RoadMapAccessPermission.builder().userId("co-teacher")
                .permission(ERoadMapPermission.EDIT).build()));
        var response = RoadmapResponse.builder().id("r1").build();
        when(nodeStatusRepo.findAllByUserIdAndRoadmapIdInAndAllocationIdIsNull(any(), anyCollection()))
                .thenReturn(List.of());

        enricher.enrich(List.of(roadmap), List.of(response), Map.of(), "co-teacher",
                RoadmapCatalogEnricher.Source.BY_PERMISSION);

        assertThat(response.getPreview().getNodes()).hasSize(2);
    }

    @Test
    void publicListWithoutExplicitPublishHasNoPreviewProgressOrUpdatedAt() {
        var roadmap = roadmap("r1", "teacher", List.of(positioned("a", 0, 0)));
        roadmap.setUpdatedDate(new Date());
        var response = RoadmapResponse.builder().id("r1").build();
        when(nodeStatusRepo.findAllByUserIdAndRoadmapIdInAndAllocationIdIsNull(any(), anyCollection()))
                .thenReturn(List.of());

        enricher.enrich(List.of(roadmap), List.of(response), Map.of(), "someone",
                RoadmapCatalogEnricher.Source.PUBLISHED);

        assertThat(response.getPreview()).isNull();
        assertThat(response.getProgress()).isNull();
        assertThat(response.getUpdatedAt()).isNull();
    }

    @Test
    void publicListShowsPublishedEvenToTheOwner() {
        var roadmap = roadmap("r1", "teacher", List.of(positioned("a", 0, 0), positioned("draft", 0, 100)));
        var response = RoadmapResponse.builder().id("r1").build();
        when(nodeStatusRepo.findAllByUserIdAndRoadmapIdInAndAllocationIdIsNull(any(), anyCollection()))
                .thenReturn(List.of());

        enricher.enrich(List.of(roadmap), List.of(response),
                Map.of("r1", published("r1", List.of(positioned("a", 0, 0)), Instant.EPOCH)), "teacher",
                RoadmapCatalogEnricher.Source.PUBLISHED);

        assertThat(response.getPreview().getNodes()).hasSize(1);
    }

    @Test
    void latestChangeUsesWhicheverTimestampExistsAndIsNullWhenNone() {
        var roadmap = new RoadMap();
        assertThat(RoadmapCatalogEnricher.latestChange(roadmap)).isNull();

        roadmap.setUpdatedDate(Date.from(Instant.parse("2026-11-01T00:00:00Z")));
        assertThat(RoadmapCatalogEnricher.latestChange(roadmap)).isEqualTo(Instant.parse("2026-11-01T00:00:00Z"));

        roadmap.setRealtimeMillis(Instant.parse("2026-10-01T00:00:00Z").toEpochMilli());
        assertThat(RoadmapCatalogEnricher.latestChange(roadmap)).isEqualTo(Instant.parse("2026-11-01T00:00:00Z"));

        roadmap.setUpdatedDate(null);
        assertThat(RoadmapCatalogEnricher.latestChange(roadmap)).isEqualTo(Instant.parse("2026-10-01T00:00:00Z"));
    }

    // ---- 3.3 progress ----

    private RoadmapResponse enrichOwnerList(RoadMap roadmap, String viewer, List<NodeProgressTracking> trackings) {
        var response = RoadmapResponse.builder().id(roadmap.getId()).build();
        when(nodeStatusRepo.findAllByUserIdAndRoadmapIdInAndAllocationIdIsNull(eq(viewer), anyCollection()))
                .thenReturn(trackings);
        enricher.enrich(List.of(roadmap), List.of(response), Map.of(), viewer,
                RoadmapCatalogEnricher.Source.OWNER);
        return response;
    }

    private static List<Node> eightNodes() {
        return java.util.stream.IntStream.range(0, 8).mapToObj(i -> positioned("n" + i, 0, i * 100)).toList();
    }

    @Test
    void threeDoneAndOneSkipOutOfEightIsThreeOfEight() {
        var response = enrichOwnerList(roadmap("r1", "u", eightNodes()), "u", List.of(
                tracking("r1", "n0", ENodeStatus.DONE), tracking("r1", "n1", ENodeStatus.DONE),
                tracking("r1", "n2", ENodeStatus.DONE), tracking("r1", "n3", ENodeStatus.SKIP),
                tracking("r1", "n4", ENodeStatus.IN_PROGRESS), tracking("r1", "n5", ENodeStatus.PENDING)));

        assertThat(response.getProgress().getDone()).isEqualTo(3);
        assertThat(response.getProgress().getTotal()).isEqualTo(8);
    }

    @Test
    void noTrackingRecordsMeansZeroDoneNotNull() {
        var response = enrichOwnerList(roadmap("r1", "u", eightNodes()), "u", List.of());

        assertThat(response.getProgress().getDone()).isZero();
        assertThat(response.getProgress().getTotal()).isEqualTo(8);
    }

    @Test
    void doneRecordsOfRemovedNodesAreNotCounted() {
        var response = enrichOwnerList(roadmap("r1", "u", List.of(positioned("n0", 0, 0))), "u", List.of(
                tracking("r1", "n0", ENodeStatus.DONE), tracking("r1", "deleted-node", ENodeStatus.DONE)));

        assertThat(response.getProgress().getDone()).isEqualTo(1);
        assertThat(response.getProgress().getTotal()).isEqualTo(1);
    }

    @Test
    void trackingOfAnotherRoadmapIsIgnored() {
        var response = enrichOwnerList(roadmap("r1", "u", List.of(positioned("n0", 0, 0))), "u", List.of(
                tracking("other-roadmap", "n0", ENodeStatus.DONE)));

        assertThat(response.getProgress().getDone()).isZero();
    }

    @Test
    void progressQueryOnlyReadsSelfStudyRecordsOfTheCallerInOneBatch() {
        var first = roadmap("r1", "u", List.of(positioned("n0", 0, 0)));
        var second = roadmap("r2", "u", List.of(positioned("n0", 0, 0)));
        var responses = List.of(RoadmapResponse.builder().id("r1").build(), RoadmapResponse.builder().id("r2").build());
        when(nodeStatusRepo.findAllByUserIdAndRoadmapIdInAndAllocationIdIsNull(eq("u"), anyCollection()))
                .thenReturn(List.of(tracking("r1", "n0", ENodeStatus.DONE)));

        enricher.enrich(List.of(first, second), responses, Map.of(), "u", RoadmapCatalogEnricher.Source.OWNER);

        verify(nodeStatusRepo).findAllByUserIdAndRoadmapIdInAndAllocationIdIsNull("u", List.of("r1", "r2"));
        assertThat(responses.get(0).getProgress().getDone()).isEqualTo(1);
        assertThat(responses.get(1).getProgress().getDone()).isZero();
    }

    @Test
    void anonymousCallerGetsNoProgressAndNoTrackingQuery() {
        var roadmap = roadmap("r1", "teacher", List.of(positioned("a", 0, 0)));
        var response = RoadmapResponse.builder().id("r1").build();

        enricher.enrich(List.of(roadmap), List.of(response),
                Map.of("r1", published("r1", List.of(positioned("a", 0, 0)), Instant.EPOCH)), null,
                RoadmapCatalogEnricher.Source.PUBLISHED);

        assertThat(response.getProgress()).isNull();
        assertThat(response.getPreview()).isNotNull();
        verifyNoInteractions(nodeStatusRepo);
    }

    @Test
    void emptyListDoesNotQueryAnything() {
        enricher.enrich(List.of(), List.of(), Map.of(), "u", RoadmapCatalogEnricher.Source.OWNER);

        verify(nodeStatusRepo, never()).findAllByUserIdAndRoadmapIdInAndAllocationIdIsNull(any(), anyCollection());
    }
}
