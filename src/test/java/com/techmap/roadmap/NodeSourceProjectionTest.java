package com.techmap.roadmap;

import com.techmap.roadmap.service.NodeSourceProjection;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class NodeSourceProjectionTest {
    @Test void preservesCanonicalRevisionAndCleansActiveHtml() {
        var value = NodeSourceProjection.project("<p>REST &amp; Java</p><script>hidden()</script>", 2L);
        assertThat(value.plainText()).isEqualTo("REST & Java");
        assertThat(value.revision()).isEqualTo("current-r2:" + value.rawContentHash());
        assertThat(value.rawContentHash()).hasSize(64);
    }

    @Test void legacyAndChangedRevisionRemainDistinct() {
        var legacy = NodeSourceProjection.project(null, null);
        assertThat(legacy.plainText()).isEmpty();
        assertThat(legacy.revision()).startsWith("current-rlegacy:");
        assertThat(NodeSourceProjection.project(null, 1L).rawContentHash()).isEqualTo(legacy.rawContentHash());
        assertThat(NodeSourceProjection.project(null, 1L).revision()).isNotEqualTo(legacy.revision());
    }
}
