package com.techmap.roadmap;

import com.techmap.roadmap.controller.EmbeddingSourceController;
import com.techmap.roadmap.entity.Node;
import com.techmap.roadmap.entity.RoadMap;
import com.techmap.roadmap.repository.impl.RoadMapRepository;
import com.techmap.roadmap.service.NodeSourceProjection;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class EmbeddingSourceControllerTest {
    private final RoadMapRepository repo = mock(RoadMapRepository.class);
    private final EmbeddingSourceController controller = new EmbeddingSourceController(repo);

    @Test void returnsOneConsistentCurrentSnapshot() {
        String html = "<p>REST &amp; Java</p><script>hidden()</script>";
        var roadmap = RoadMap.builder().sourceRevision(3L).nodes(List.of(Node.builder().nodeId("n").content(html).build())).build();
        when(repo.findById("r")).thenReturn(Optional.of(roadmap));
        var result = controller.snapshot("r");
        var expected = NodeSourceProjection.project(html, 3L);
        assertThat(result.state()).isEqualTo("ACTIVE");
        assertThat(result.roadmapRevision()).isEqualTo(3L);
        assertThat(result.nodes()).hasSize(1);
        assertThat(result.nodes().get(0).plainText()).isEqualTo(expected.plainText());
        assertThat(result.nodes().get(0).sourceRevision()).isEqualTo(expected.revision());
        assertThat(result.nodes().get(0).rawContentHash()).isEqualTo(expected.rawContentHash());
        verify(repo, times(1)).findById("r");
        verifyNoMoreInteractions(repo);
    }

    @Test void deletionAndMissingSourceAreDistinct() {
        var roadmap = RoadMap.builder().sourceRevision(4L).nodes(List.of(Node.builder().nodeId("n").build())).build();
        roadmap.setIsDeleted(true);
        when(repo.findById("r")).thenReturn(Optional.of(roadmap));
        assertThat(controller.snapshot("r").state()).isEqualTo("DELETED");
        assertThat(controller.snapshot("r").nodes()).isEmpty();
        roadmap.setSourceRevision(null);
        assertThatThrownBy(() -> controller.snapshot("r")).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        when(repo.findById("missing")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> controller.snapshot("missing")).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test void snapshotsReflectCreatedEditedAndRemovedNodesWithoutWritingSource() {
        var roadmap = RoadMap.builder().sourceRevision(1L).nodes(List.of()).build();
        when(repo.findById("r")).thenReturn(Optional.of(roadmap));
        assertThat(controller.snapshot("r").nodes()).isEmpty();
        var node = Node.builder().nodeId("n").content("<p>First</p>").build();
        roadmap.setNodes(List.of(node));
        roadmap.setSourceRevision(2L);
        var created = controller.snapshot("r").nodes().get(0);
        assertThat(created.plainText()).isEqualTo("First");
        node.setContent("<p>Changed</p>");
        roadmap.setSourceRevision(3L);
        var edited = controller.snapshot("r").nodes().get(0);
        assertThat(edited.plainText()).isEqualTo("Changed");
        assertThat(edited.sourceRevision()).isNotEqualTo(created.sourceRevision());
        roadmap.setNodes(List.of());
        roadmap.setSourceRevision(4L);
        assertThat(controller.snapshot("r").nodes()).isEmpty();
        verify(repo, never()).save(any());
    }

    @Test void duplicateNodeIdsFailClosedRatherThanCreateAmbiguousSnapshot() {
        var node = Node.builder().nodeId("n").content("text").build();
        var roadmap = RoadMap.builder().sourceRevision(1L).nodes(List.of(node, node)).build();
        when(repo.findById("r")).thenReturn(Optional.of(roadmap));
        assertThatThrownBy(() -> controller.snapshot("r")).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }
}
