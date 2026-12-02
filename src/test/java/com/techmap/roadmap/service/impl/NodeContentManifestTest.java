package com.techmap.roadmap.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class NodeContentManifestTest {
    @Test
    void buildsOrderedManifestAndIgnoresEmptyInlineAndLayoutNodes() {
        var manifest = NodeContentManifest.build("""
                <div><h2>Java&nbsp; basics</h2><p>Read <a href='/x'>this link</a> carefully.</p>
                <hr><p>   <br> </p><div><span>inline only</span></div></div>
                """);

        assertThat(manifest.blocks()).extracting(NodeContentManifest.Block::type)
                .containsExactly("heading", "paragraph");
        assertThat(manifest.blocks()).extracting(NodeContentManifest.Block::requiredMillis)
                .containsExactly(3_000L, 3_000L);
        assertThat(manifest.totalWeightMillis()).isEqualTo(6_000L);
        assertThat(manifest.semanticBlockCount()).isEqualTo(2);
    }

    @Test
    void splitsLongTextWithoutIncreasingParentWeight() {
        String words = java.util.stream.IntStream.range(0, 121).mapToObj(i -> "word" + i)
                .collect(java.util.stream.Collectors.joining(" "));

        var manifest = NodeContentManifest.build("<p>" + words + "</p>");

        assertThat(manifest.blocks()).hasSize(2);
        assertThat(manifest.semanticBlockCount()).isEqualTo(1);
        assertThat(manifest.blocks()).extracting(NodeContentManifest.Block::requiredMillis)
                .containsExactly(6_500L, 6_500L);
        assertThat(manifest.totalWeightMillis()).isEqualTo(13_000L);
    }

    @Test
    void groupsListsAndTablesAndSplitsCodeAtApprovedBoundaries() {
        String list = "<ul>" + java.util.stream.IntStream.range(0, 6)
                .mapToObj(i -> "<li>item " + i + " words</li>").collect(java.util.stream.Collectors.joining()) + "</ul>";
        String rows = "<table><thead><tr><th>Header</th></tr></thead><tbody>" +
                java.util.stream.IntStream.range(0, 11).mapToObj(i -> "<tr><td>row " + i + "</td></tr>")
                        .collect(java.util.stream.Collectors.joining()) + "</tbody></table>";
        String code = "<pre>" + java.util.stream.IntStream.range(0, 21).mapToObj(i -> "line" + i)
                .collect(java.util.stream.Collectors.joining("\n")) + "</pre>";

        var manifest = NodeContentManifest.build(list + rows + code);

        assertThat(manifest.blocks()).extracting(NodeContentManifest.Block::type)
                .containsExactly("list", "list", "table", "table", "code", "code");
        assertThat(manifest.blocks().stream().filter(b -> b.type().equals("table"))
                .map(NodeContentManifest.Block::requiredMillis).toList()).containsExactly(5_000L, 5_000L);
        assertThat(manifest.blocks().stream().filter(b -> b.type().equals("code"))
                .map(NodeContentManifest.Block::requiredMillis).toList()).containsExactly(5_000L, 5_000L);
        assertThat(manifest.semanticBlockCount()).isEqualTo(3);
    }

    @Test
    void countsImageAndOnlySupportedReadyCapableEmbeds() {
        var manifest = NodeContentManifest.build("""
                <div data-image-wrap='true'><img src='/image.png' alt='diagram'></div>
                <iframe src='https://www.youtube.com/embed/abc'></iframe>
                <iframe src='https://example.invalid/embed/abc'></iframe>
                <div data-video-wrap='true'><video src='/clip.mp4'></video></div>
                """);

        assertThat(manifest.blocks()).extracting(NodeContentManifest.Block::type)
                .containsExactly("image", "embed", "embed");
        assertThat(manifest.totalWeightMillis()).isEqualTo(15_000L);
        assertThat(manifest.semanticBlockCount()).isEqualTo(3);
    }

    @Test
    void emptyHtmlHasNoManifestOrWeight() {
        var manifest = NodeContentManifest.build("<div> \n <hr><br><p>&nbsp;</p></div>");
        assertThat(manifest.blocks()).isEmpty();
        assertThat(manifest.totalWeightMillis()).isZero();
        assertThat(manifest.semanticBlockCount()).isZero();
    }
}
